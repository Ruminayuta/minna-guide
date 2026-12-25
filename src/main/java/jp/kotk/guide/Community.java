package jp.kotk.guide;

import java.security.Principal;
import java.util.*;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.ui.Model;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;
import static jp.kotk.guide.Library.*;

record Notice(String id,String label,String title,String guideId,int revision,String anchor,boolean seen) {}
record Credit(String title,String guideId,String questionId,String body) {}
record Recent(String guideId,String title,int positionNo,boolean done,int revision) {}

@Service
class Community {
    private final JdbcClient db;
    Community(JdbcClient db){this.db=db;}

    boolean blocked(String one,String other) {
        return db.sql("""
            select count(*) from blocks where (username=? and blocked=?) or (username=? and blocked=?)
            """).params(one,other,other,one).query(Integer.class).single()>0;
    }

    void allow(String one,String other) {
        if(blocked(one,other))throw new ResponseStatusException(FORBIDDEN);
    }

    boolean favorite(String name,String id) {
        return db.sql("select count(*) from favorites where username=? and guide_id=?")
            .params(name,id).query(Integer.class).single()>0;
    }

    @Transactional
    public void favorite(String name,String id,boolean add) {
        if(add&&!favorite(name,id))db.sql("insert into favorites values(?,?)").params(name,id).update();
        if(!add)db.sql("delete from favorites where username=? and guide_id=?").params(name,id).update();
    }

    void notice(String recipient,String actor,Guide g,String anchor,String label) {
        if(recipient.equals(actor)||blocked(actor,recipient))return;
        db.sql("insert into notices(id,recipient,guide_id,revision,anchor,label) values(?,?,?,?,?,?)")
            .params(id(),recipient,g.id(),g.revision(),anchor,label).update();
    }

    void published(Guide g,boolean firstPublic) {
        if(g.accessMode().equals("PUBLIC")&&firstPublic) {
            for(String follower:people("followers",g.author()))
                notice(follower,g.author(),g,"","フォロー中の人がガイドを公開しました");
        }
        if(g.revision()>1)for(String person:db.sql("select username from favorites where guide_id=?")
                .param(g.id()).query(String.class).list())
            notice(person,g.author(),g,"","お気に入りのガイドが更新されました");
    }

    void message(Guide g,String actor,Question q,String body,boolean answer) {
        Set<String> sent=new HashSet<>();
        if(answer) {
            notice(q.author(),actor,g,q.id(),"あなたの質問に回答が届きました");
            sent.add(q.author());
            for(String name:db.sql("select username from reactions where target=?").param(q.id()).query(String.class).list()){
                if(sent.add(name))notice(name,actor,g,q.id(),"気になる質問に回答が届きました");
            }
        }
        var matches=Pattern.compile("@([\\p{L}\\p{N}_-]{2,24})(?![\\p{L}\\p{N}_-])").matcher(body);
        while(matches.find()){
            String name=matches.group(1);
            if(!sent.add(name))continue;
            if(db.sql("select count(*) from members where username=?").param(name).query(Integer.class).single()==0)continue;
            allow(name,actor);
            notice(name,actor,g,q.id(),"メンションが届きました");
        }
    }

    private List<String> people(String group,String name) {
        String sql=switch(group) {
            case "followers" -> "select follower from follows where followed=?";
            case "following" -> "select followed from follows where follower=?";
            default -> "select blocked from blocks where username=?";
        };
        return db.sql(sql+" order by 1").param(name).query(String.class).list();
    }

    void profile(String name,String who,Model m) {
        if(db.sql("select count(*) from members where username=?").param(name).query(Integer.class).single()==0)
            throw new ResponseStatusException(NOT_FOUND);
        m.addAttribute("name",name);
        m.addAttribute("bio",db.sql("select bio from profiles where username=?").param(name).query(String.class).optional().orElse(""));
        m.addAttribute("followers",people("followers",name));
        m.addAttribute("following",people("following",name));
        m.addAttribute("blocked",people("blocked",who).contains(name));
        m.addAttribute("works",db.sql(SELECT+" where g.access_mode='PUBLIC' and g.author=? order by g.updated desc")
            .param(name).query(Guide.class).list());
        m.addAttribute("credits",db.sql("""
            select g.title,g.id guide_id,q.id question_id,m.body from notes n join messages m on m.id=n.message_id
            join questions q on q.id=m.question_id join guides g on g.id=q.guide_id and g.revision=q.revision
            where m.author=? and g.access_mode='PUBLIC'
            and not exists(select 1 from muted h where h.message_id=m.id and h.username=?)
            and not exists(select 1 from suppressed where target in (q.id,m.id)) order by n.created desc
            """).params(name,who).query(Credit.class).list());
    }

    @Transactional
    public void relation(String who,String name,String action) {
        require(!name.equals(who));
        require(db.sql("select count(*) from members where username=?").param(name).query(Integer.class).single()>0);
        switch(action) {
            case "follow" -> {
                allow(who,name);
                if(!people("following",who).contains(name))
                    db.sql("insert into follows values(?,?)").params(who,name).update();
            }
            case "unfollow" -> db.sql("delete from follows where follower=? and followed=?").params(who,name).update();
            case "block" -> {
                if(!people("blocked",who).contains(name))db.sql("insert into blocks values(?,?)").params(who,name).update();
                db.sql("delete from follows where (follower=? and followed=?) or (follower=? and followed=?)")
                    .params(who,name,name,who).update();
            }
            case "unblock" -> db.sql("delete from blocks where username=? and blocked=?").params(who,name).update();
            default -> require(false);
        }
    }

    // 表示時にも現在の閲覧範囲に絞り、限定URLは公開プロフィールに載せない。
    static final String VISIBLE="""
        g.access_mode<>'TRASH' and (g.author=:who or g.access_mode='PUBLIC' or
        (g.access_mode='LINK' and exists(select 1 from link_readers lr where lr.guide_id=g.id and lr.username=:who)) or
        exists(select 1 from invitations i where i.guide_id=g.id and i.username=:who))
        """;

    void shelf(String who,Model m) {
        m.addAttribute("stars",db.sql(SELECT+" join favorites f on f.guide_id=g.id where f.username=:who and "+VISIBLE+" order by g.updated desc")
            .param("who",who).query(Guide.class).list());
        m.addAttribute("feed",db.sql(SELECT+"""
            join follows f on f.followed=g.author where f.follower=? and g.access_mode='PUBLIC'
            order by g.updated desc limit 20
            """).param(who).query(Guide.class).list());
        m.addAttribute("recent",db.sql("""
            select g.id guide_id,g.title,p.position_no,p.done,g.revision from progress p join guides g
              on p.guide_id=g.id and p.revision=g.revision
            where p.username=:who and
            """+VISIBLE+" order by p.changed desc limit 30").param("who",who).query(Recent.class).list());
        m.addAttribute("notifications",db.sql("""
            select n.id,n.label,g.title,g.id guide_id,n.revision,n.anchor,n.seen from notices n join guides g on n.guide_id=g.id
            where n.recipient=:who and n.revision=g.revision and
            """+VISIBLE+" order by n.created desc limit 50").param("who",who).query(Notice.class).list());
        m.addAttribute("blocks",people("blocked",who));
    }
}
