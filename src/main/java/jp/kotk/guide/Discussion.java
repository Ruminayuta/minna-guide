package jp.kotk.guide;

import java.security.Principal;
import java.util.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;
import static jp.kotk.guide.Library.*;

record Question(String id,int positionNo,int startAt,int endAt,String phrase,String author,
                String body,int votes,boolean voted,String sourceQuestion) {}
record Message(String id,String questionId,String author,String body,String kind,boolean pinned,
               boolean best,String note,int votes,boolean voted,String parentId,String forkId) {}
record ThreadView(Question question,List<Message> messages) {}
record Post(String action,String target,String text,int revision,int position,int start,int end) {}

@RestController
class Discussion {
    private final Library library;
    private final JdbcClient db;
    private final Transfers transfers;
    private final Community people;
    Discussion(Library library, JdbcClient db, Transfers transfers,Community people) {
        this.people=people;
        this.transfers=transfers;
        this.library=library;
        this.db=db;
    }



    String track(Guide guide) {
        var cutoff=java.time.LocalDateTime.now().minusDays(7);
        var dates=db.sql("""
            select q.id,q.created,min(m.created) first_answer
            from questions q left join messages m
              on m.question_id=q.id and m.kind='ANSWER' and m.author=?
              and not exists(select 1 from direct_answers d where d.answer_id=m.id)
              and not exists(select 1 from suppressed where target=m.id)
            where q.guide_id=? and q.revision=? and q.created<=? and q.author<>? and q.body<>''
            and not exists(select 1 from suppressed where target=q.id)
            and not exists(select 1 from question_links l where l.copy_id=q.id)
            group by q.id,q.created order by q.created desc,q.id limit 10
            """).params(guide.author(),guide.id(),guide.revision(),cutoff,guide.author())
            .query((rs,n)->{
                var at=rs.getTimestamp("first_answer");
                return at!=null && !at.toLocalDateTime().isAfter(rs.getTimestamp("created").toLocalDateTime().plusDays(7));
            }).list();
        if(dates.size()<5)return "この版での作成者の回答実績は集計中です。";
        long answered=dates.stream().filter(Boolean::booleanValue).count();
        return "この版の直近"+dates.size()+"件のうち、作成者が7日以内に回答した質問は"+answered+"件です。";
    }

    boolean liked(String id,String who) {
        return db.sql("select count(*) from reactions where target=? and username=?")
            .params(id,who).query(Integer.class).single()>0;
    }

    List<ThreadView> threads(String id,int rev,String who) {
        var questions=db.sql("""
            select q.*, (select source_question from forks where question_id=q.id) source_question, (select count(*) from reactions r where r.target=q.id) votes,
            exists(select 1 from reactions r where r.target=q.id and r.username=?) voted
            from questions q where q.guide_id=? and q.revision=? and not exists(select 1 from suppressed where target=q.id) order by votes desc,q.created
            """).params(who,id,rev).query(Question.class).list();
        var messages=db.sql("""
            select m.*, n.body note,
            (select parent_id from direct_answers where answer_id=m.id) parent_id,
            (select question_id from forks where parent_id=m.id) fork_id, (select count(*) from reactions r where r.target=m.id) votes,
            exists(select 1 from reactions r where r.target=m.id and r.username=?) voted
            from messages m join questions q on q.id=m.question_id left join notes n on n.message_id=m.id
            where q.guide_id=? and q.revision=?
            and not exists(select 1 from suppressed where target=m.id)
            and not exists(select 1 from muted h where h.message_id=m.id and h.username=?)
            order by m.pinned desc,m.best desc,m.kind,m.created
            """).params(who,id,rev,who).query(Message.class).list();
        Map<String,List<Message>> groups=new HashMap<>();
        for (Message m:messages) groups.computeIfAbsent(m.questionId(), k->new ArrayList<>()).add(m);
        return questions.stream().filter(q->!q.body().isEmpty() || groups.containsKey(q.id()))
            .map(q->new ThreadView(q,groups.getOrDefault(q.id(),List.of()))).toList();
    }

    @PostMapping("/g/{guideId}/post")
    @Transactional
    Map<String,String> post(@PathVariable String guideId,@RequestBody Post p,Principal user) {
        String who=user.getName();
        db.sql("select id from guides where id=? for update").param(guideId).query(String.class).optional();
        Guide g=library.find(guideId,who);
        if ("withdraw".equals(p.action())) {
            withdraw(g,p,who);
            return Map.of("id",p.target());
        }
        if (g.revision()!=p.revision()) throw new ResponseStatusException(CONFLICT);
        String target=p.target();
        if(List.of("ask","REPLY","ANSWER","direct","directSplit","split").contains(String.valueOf(p.action()))) {
            db.sql("select username from members where username=? for update").param(who).query(String.class).single();
            int count=db.sql("select count(*) from posts where author=? and created>?")
                .params(who,java.time.LocalDateTime.now().minusMinutes(1)).query(Integer.class).single();
            if(count>=12)throw new ResponseStatusException(TOO_MANY_REQUESTS);
        }
        String result=id();
        if ("ask".equals(p.action()) || "transfer".equals(p.action())) {
            List<Step> steps=library.steps(guideId,g.revision());
            require(p.position()>0 && p.position()<=steps.size());
            Step step=steps.get(p.position()-1);
            String phrase;
            // 文字は半開区間。写真全体は -1、目印は -2 から順に割り当てる。
            if(p.start()<0 && p.start()==p.end()) {
                phrase=StepTools.photoLabel(step.tools(),-p.start()-1);
            } else {
                require(p.start()>=0 && p.end()<=step.body().length() && p.start()<p.end());
                phrase=step.body().substring(p.start(),p.end());
            }
            require(valid(phrase,300) && !Character.isLowSurrogate(phrase.charAt(0)) &&
                !Character.isHighSurrogate(phrase.charAt(phrase.length()-1)));
            if ("transfer".equals(p.action())) {
                library.owner(g,who);
                return Map.of("id",transfers.attach(g,p,phrase));
            }
            people.allow(g.author(),who);
            require(valid(p.text(),600));
            db.sql("insert into questions values(?,?,?,?,?,?,?,?,?,current_timestamp)")
                .params(result,guideId,p.revision(),p.position(),p.start(),p.end(),phrase,who,p.text().strip()).update();
            people.notice(g.author(),who,g,result,"ガイドに質問が届きました");
        } else if ("vote".equals(p.action()) && guideId.equals(target)) {
            toggle(target,who);
        } else {
            respond(p,who,g,result);
        }
        if("vote".equals(p.action())) {
            int count=db.sql("select count(*) from reactions where target=?").param(target).query(Integer.class).single();
            return Map.of("id",target,"votes",String.valueOf(count),"voted",String.valueOf(liked(target,who)));
        }
        return Map.of("id",result);
    }

    // 全版で質問文を消す。ほかの人が書いた回答や返信は残す。
    private void withdrawQuestion(String target) {
        String original=db.sql("select original_id from question_links where copy_id=?")
            .param(target).query(String.class).optional().orElse(target);
        var ids=db.sql("select copy_id from question_links where original_id=? union select id from questions where id=?")
            .params(original,original).query(String.class).list();
        for(String id:ids) {
            db.sql("update questions set body='' where id=?").param(id).update();
            db.sql("delete from reactions where target=?").param(id).update();
        }
    }

    private void withdraw(Guide g,Post p,String who) {
        int own=db.sql("select count(*) from posts where guide_id=? and revision=? and id=? and author=?")
            .params(g.id(),p.revision(),p.target(),who).query(Integer.class).single();
        if(own!=1)throw new ResponseStatusException(FORBIDDEN);
        if(db.sql("select count(*) from questions where id=?").param(p.target()).query(Integer.class).single()==1) {
            withdrawQuestion(p.target());
            return;
        }
        String original=db.sql("""
            select original_id from message_links where copy_id=?
            """).param(p.target()).query(String.class).optional().orElse(p.target());
        var ids=db.sql("select copy_id from message_links where original_id=? union select id from messages where id=?")
            .params(original,original).query(String.class).list();
        for(String id:ids) {
            // 独立した質問にも返信本文が複製されている。
            db.sql("select question_id from forks where parent_id=?").param(id)
                .query(String.class).optional().ifPresent(this::withdrawQuestion);
            // 投稿数の制限と通報履歴のため、本文を消して投稿記録だけ残す。
            db.sql("update messages set body='',pinned=false,best=false where id=?").param(id).update();
            db.sql("delete from notes where message_id=?").param(id).update();
            db.sql("delete from reactions where target=?").param(id).update();
            db.sql("delete from hidden_messages where message_id=?").param(id).update();
            db.sql("insert into suppressed select id from messages where id=? and not exists(select 1 from suppressed where target=?)")
                .params(id,id).update();
        }
    }

    private void toggle(String target,String who) {
        if (liked(target,who)) db.sql("delete from reactions where target=? and username=?").params(target,who).update();
        else db.sql("insert into reactions values(?,?)").params(target,who).update();
    }

    private void split(Guide g,String who,Message answer,Question source,String newId) {
        if(!answer.author().equals(who))throw new ResponseStatusException(FORBIDDEN);
        require(answer.kind().equals("ANSWER") && answer.parentId()!=null);
        var reply=db.sql("""
            select body,author from messages where id=? and kind='REPLY' and question_id=?
            and not exists(select 1 from suppressed where target=messages.id)
            and not exists(select 1 from forks where parent_id=?)
            """).params(answer.parentId(),source.id(),answer.parentId())
            .query((rs,i)->new String[]{rs.getString("body"),rs.getString("author")})
            .optional().orElseThrow(()->new ResponseStatusException(CONFLICT));
        people.allow(who,reply[1]);
        require(reply[0].length()<=600);
        db.sql("insert into questions values(?,?,?,?,?,?,?,?,?,current_timestamp)")
            .params(newId,g.id(),g.revision(),source.positionNo(),source.startAt(),source.endAt(),source.phrase(),
                reply[1],reply[0]).update();
        db.sql("insert into forks values(?,?,?)").params(answer.parentId(),newId,source.id()).update();
        db.sql("delete from direct_answers where answer_id=?").param(answer.id()).update();
        db.sql("update messages set question_id=?,best=false,pinned=false where id=?").params(newId,answer.id()).update();
        people.notice(reply[1],who,g,newId,"返信の疑問に回答が付き、質問として独立しました");
    }

    private void respond(Post p,String who,Guide g,String result) {
        String target=p.target();
        require(valid(target,36) && p.action()!=null);
        var thread=threads(g.id(),g.revision(),who).stream()
            .filter(t->t.question().id().equals(target) || t.messages().stream().anyMatch(m->m.id().equals(target)))
            .findFirst().orElseThrow(()->new ResponseStatusException(NOT_FOUND));
        String q=thread.question().id();
        if(q.equals(target)&&thread.question().body().isEmpty())throw new ResponseStatusException(CONFLICT);
        if (p.action().equals("vote")) {
            toggle(target,who);
            return;
        }
        if(!p.action().equals("hide")) {
            people.allow(who,g.author());
            people.allow(who,thread.question().author());
        }
        if (q.equals(target)) {
            require(List.of("ANSWER","REPLY").contains(p.action()) && valid(p.text(),p.action().equals("REPLY")?600:1200));
            db.sql("insert into messages(id,question_id,author,body,kind) values(?,?,?,?,?)")
                .params(result,q,who,p.text().strip(),p.action()).update();
            people.message(g,who,thread.question(),p.text(),p.action().equals("ANSWER"));
            return;
        }
        Message msg=thread.messages().stream().filter(m->m.id().equals(target)).findFirst().orElseThrow();
        if(p.action().equals("hide")) {
            String original=db.sql("select original_id from message_links where copy_id=?")
                .param(msg.id()).query(String.class).optional().orElse(msg.id());
            db.sql("insert into hidden_messages values(?,?)").params(who,original).update();
            return;
        }
        if(p.action().equals("split")) {
            split(g,who,msg,thread.question(),result);
            return;
        }
        if(p.action().equals("direct")||p.action().equals("directSplit")) {
            require(msg.kind().equals("REPLY") && msg.forkId()==null && valid(p.text(),1200));
            people.allow(who,msg.author());
            String answerId=id();
            db.sql("insert into messages(id,question_id,author,body,kind) values(?,?,?,?,'ANSWER')")
                .params(answerId,q,who,p.text().strip()).update();
            db.sql("insert into direct_answers values(?,?)").params(answerId,msg.id()).update();
            if(p.action().equals("directSplit")) {
                var direct=new Message(answerId,q,who,p.text(),"ANSWER",false,false,null,0,false,msg.id(),null);
                split(g,who,direct,thread.question(),result);
            } else people.notice(msg.author(),who,g,q,"あなたの返信に回答が届きました");
            return;
        }
        require(msg.kind().equals("ANSWER"));
        if (p.action().equals("best")) {
            if (!thread.question().author().equals(who)) throw new ResponseStatusException(FORBIDDEN);
            db.sql("update messages set best=false where question_id=?").param(q).update();
            if (!msg.best()) db.sql("update messages set best=true where id=?").param(target).update();
            return;
        }
        library.owner(g,who);
        switch(p.action()) {
            case "pin" -> {
                db.sql("update messages set pinned=false where question_id=?").param(q).update();
                if (!msg.pinned()) db.sql("update messages set pinned=true where id=?").param(target).update();
            }
            case "adopt" -> {
                require(valid(p.text(),600));
                if(msg.note()==null)people.notice(msg.author(),who,g,q,"回答がガイドに採用されました");
                db.sql("delete from notes where message_id=?").param(target).update();
                db.sql("insert into notes(message_id,body) values(?,?)").params(target,p.text().strip()).update();
            }
            case "unadopt" -> db.sql("delete from notes where message_id=?").param(target).update();
            default -> throw new ResponseStatusException(BAD_REQUEST);
        }
    }
}
