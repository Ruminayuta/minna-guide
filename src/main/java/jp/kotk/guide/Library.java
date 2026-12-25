package jp.kotk.guide;

import java.security.Principal;
import java.util.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

record Guide(String id, String author, String title, String topic, String summary,
             String accessMode, int revision, int likes) {}
record Step(int positionNo, String heading, String body, int seconds,String tools) {
    Step(int n,String heading,String body,int seconds) {
        this(n,heading,body,seconds,"[]");
    }
}
record Form(String title, String topic, String summary, String accessMode,
            String guests, int revision, List<Step> steps,String reason,boolean minor) {
    Form(String title,String topic,String summary,String accessMode,String guests,int revision,List<Step> steps) {
        this(title,topic,summary,accessMode,guests,revision,steps,"",false);
    }
}

@Service
class Library {
    final JdbcClient db;
    static final List<String> TOPICS = List.of("料理","IT・学習","暮らし","お出かけ","仕事・就活","趣味・DIY","スポーツ・運動","その他");
    static final String SELECT = """
        select g.*, (select count(*) from reactions r where r.target=g.id) likes from guides g
        """;

    private final Community people;
    private final Sharing sharing;
    private final Changes changes;
    Library(JdbcClient db,Community people,Sharing sharing,Changes changes) {
        this.db=db;this.people=people;this.sharing=sharing;this.changes=changes;
    }

    static String viewer(Principal user) { return user == null ? "" : user.getName(); }
    static String id() { return UUID.randomUUID().toString(); }
    static void require(boolean ok) {
        if (!ok) throw new ResponseStatusException(BAD_REQUEST);
    }
    static boolean valid(String s, int limit) {
        return s != null && !s.isBlank() && s.length() <= limit;
    }

    Guide find(String id, String who) {
        if (id==null || !id.matches("[0-9a-f-]{36}")) throw new ResponseStatusException(NOT_FOUND);
        Guide found=db.sql(SELECT + """
            where g.id=? and g.access_mode<>'TRASH' and (g.access_mode in ('PUBLIC','LINK') or g.author=? or
            (g.access_mode='INVITE' and exists(select 1 from invitations i where i.guide_id=g.id and i.username=?)))
            """).params(id,who,who).query(Guide.class).optional()
            .orElseThrow(() -> new ResponseStatusException(NOT_FOUND));
        sharing.check(found,who);
        return found;
    }

    List<Guide> search(String q, String topic, String who) {
        return search(q,topic,who,who);
    }

    List<Guide> search(String q,String topic,String who,String viewer) {
        String scope = who.isEmpty() ? "g.access_mode='PUBLIC'" :
            "g.access_mode<>'TRASH' and (g.author=:who or exists(select 1 from invitations i where i.guide_id=g.id and i.username=:who))";
        var query = db.sql(SELECT + " where " + scope + """
             and (:topic='' or g.topic=:topic)
             and (:q='' or lower(concat(g.title,' ',g.summary)) like :term escape '!'
                or exists(select 1 from steps s where s.guide_id=g.id and s.revision=g.revision
                  and lower(concat(s.heading,' ',s.body)) like :term escape '!')
                or exists(select 1 from questions q left join messages m on m.question_id=q.id and not exists(select 1 from suppressed where target=m.id)
                  and not exists(select 1 from muted h where h.message_id=m.id and h.username=:viewer)
                  where q.guide_id=g.id and q.revision=g.revision and not exists(select 1 from suppressed where target=q.id)
                  and lower(concat(q.body,' ',m.body)) like :term escape '!'))
             order by likes desc,g.updated desc,g.id
            """).param("viewer",viewer).param("topic",topic).param("q",q).param("term","%"+q.toLowerCase(Locale.ROOT)
                .replace("!","!!").replace("%","!%").replace("_","!_")+"%");
        if (!who.isEmpty()) query.param("who",who);
        return query.query(Guide.class).list();
    }

    // 現在の閲覧権限を確認してから、公開時の範囲でも絞り込む。
    List<Integer> history(Guide g,String who) {
        return db.sql("""
            select e.revision from editions e where e.guide_id=? and
            (e.revision=? or ?=? or e.access_mode='PUBLIC'
             or (e.access_mode='LINK' and ?='LINK' and e.revision>=(select first_revision from share_links where guide_id=e.guide_id))
             or (e.access_mode='INVITE' and exists(
               select 1 from edition_members m where m.guide_id=e.guide_id
               and m.revision=e.revision and m.username=?)))
            order by e.revision desc
            """).params(g.id(),g.revision(),g.author(),who,g.accessMode(),who)
            .query(Integer.class).list();
    }

    Guide edition(Guide current,int revision,String who) {
        if (revision==current.revision()) return current;
        if (!history(current,who).contains(revision)) throw new ResponseStatusException(NOT_FOUND);
        return db.sql("""
            select e.guide_id id,g.author,e.title,e.topic,e.summary,e.access_mode,e.revision,0 likes
            from editions e join guides g on g.id=e.guide_id where e.guide_id=? and e.revision=?
            """).params(current.id(),revision).query(Guide.class).single();
    }

    List<Step> steps(String id, int rev) {
        return db.sql("select * from steps where guide_id=? and revision=? order by position_no")
            .params(id,rev).query(Step.class).list();
    }

    Form form(Guide g) {
        var guests = db.sql("select username from invitations where guide_id=? order by username")
            .param(g.id()).query(String.class).list();
        return new Form(g.title(),g.topic(),g.summary(),g.accessMode(),
            String.join(" ",guests),g.revision(),steps(g.id(),g.revision()));
    }

    void owner(Guide g, String who) {
        if (!g.author().equals(who)) throw new ResponseStatusException(FORBIDDEN);
    }

    @Transactional
    public String save(String key, String who, Form f) {
        require(valid(f.title(),90) && TOPICS.contains(f.topic()) && f.summary()!=null && f.summary().length()<=240);
        require(List.of("PUBLIC","LINK","INVITE","PRIVATE").contains(f.accessMode()));
        require(f.steps()!=null && !f.steps().isEmpty() && f.steps().size()<=50);
        String id = key.equals("new") ? id() : key;
        int rev = f.revision()+1;
        boolean wasPublic=false;
        Guide previous=null;
        if (key.equals("new")) {
            require(rev==1);
            db.sql("insert into guides(id,author,title,topic,summary,access_mode,revision) values(?,?,?,?,?,?,1)")
                .params(id,who,f.title().strip(),f.topic(),f.summary(),f.accessMode()).update();
        } else {
            previous=find(id,who);
            owner(previous,who);
            wasPublic=previous.accessMode().equals("PUBLIC");
            int changed=db.sql("""
                update guides set title=?, topic=?, summary=?, access_mode=?, revision=?, updated=current_timestamp
                where id=? and revision=? and access_mode<>'TRASH'
                """).params(f.title().strip(),f.topic(),f.summary(),f.accessMode(),rev,id,f.revision()).update();
            if (changed!=1) throw new ResponseStatusException(CONFLICT);
            db.sql("delete from invitations where guide_id=?").param(id).update();
        }
        if (f.accessMode().equals("INVITE")) {
            require(valid(f.guests(),800));
            require(!f.guests().matches("[\\s、,　]+"));
            for (String person : new LinkedHashSet<>(Arrays.asList(f.guests().strip().split("[\\s、,　]+")))) {
                if (person.equals(who) || db.sql("select username from members where username=?")
                    .param(person).query(String.class).optional().isEmpty())
                    throw new ResponseStatusException(UNPROCESSABLE_ENTITY);
                db.sql("insert into invitations values(?,?)").params(id,person).update();
            }
        }
        db.sql("""
            insert into editions(guide_id,revision,title,topic,summary,access_mode)
            select id,revision,title,topic,summary,access_mode from guides where id=?
            """).param(id).update();
        db.sql("""
            insert into edition_members select guide_id,?,username from invitations where guide_id=?
            """).params(rev,id).update();
        long size=f.steps().stream().filter(Objects::nonNull).map(Step::tools).filter(Objects::nonNull).mapToLong(String::length).sum();
        require(size<=3000000);
        int n=0;
        for (Step s : f.steps()) {
            require(s!=null && valid(s.heading(),80) && valid(s.body(),3000) && s.seconds()>=0 && s.seconds()<=86400);
            String tools=StepTools.validate(s.tools());
            db.sql("insert into steps(guide_id,revision,position_no,heading,body,seconds,tools) values(?,?,?,?,?,?,?)")
                .params(id,rev,++n,s.heading().strip(),s.body().strip(),s.seconds(),tools).update();
        }
        db.sql("delete from drafts where username=? and draft_key=?").params(who,key).update();
        changes.add(id,rev,f,previous,rev==1?List.of():steps(id,rev-1),steps(id,rev));
        sharing.refresh(id,f.accessMode(),rev);
        people.published(find(id,who),!wasPublic);
        return id;
    }
}
