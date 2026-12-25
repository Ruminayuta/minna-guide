package jp.kotk.guide;

import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.CONFLICT;

record Previous(String id,int revision,String phrase,String body,String original) {}

@Service
class Transfers {
    private final JdbcClient db;

    Transfers(JdbcClient db) { this.db=db; }

    // 同じ質問は最新の引き継ぎ元だけを候補にする。招待先を増やした版にはコピーしない。
    List<Previous> available(Guide guide) {
        return db.sql("""
            with candidates as (
              select q.*,coalesce(l.original_id,q.id) original,
              row_number() over(partition by coalesce(l.original_id,q.id) order by q.revision desc) rn
              from questions q left join question_links l on l.copy_id=q.id where q.guide_id=?
            )
            select c.id,c.revision,c.phrase,c.body,c.original
            from candidates c join editions e on e.guide_id=c.guide_id and e.revision=c.revision
            where c.rn=1 and c.revision<? and c.body<>'' and not exists(select 1 from suppressed where target=c.id)
              and
              (e.access_mode='PUBLIC' or ?='PRIVATE'
               or (e.access_mode='LINK' and ?='LINK' and e.revision>=(select first_revision from share_links where guide_id=e.guide_id))
               or (e.access_mode='INVITE' and ?='INVITE' and not exists(
                   select 1 from invitations i where i.guide_id=c.guide_id and not exists(
                     select 1 from edition_members em where em.guide_id=i.guide_id
                     and em.revision=c.revision and em.username=i.username))))
            order by c.revision desc,c.created
            """).params(guide.id(),guide.revision(),guide.accessMode(),guide.accessMode(),guide.accessMode())
            .query(Previous.class).list();
    }

    // 呼び出し元が最新版、作成者、選択範囲を検証し、ガイドをロックしている。
    String attach(Guide g,Post p,String phrase) {
        Previous old=available(g).stream().filter(q->q.id().equals(p.target())).findFirst()
            .orElseThrow(()->new ResponseStatusException(CONFLICT));
        String copy=Library.id();
        db.sql("""
            insert into questions select ?,guide_id,?,?,?,?,?,author,body,created
            from questions where id=?
            """).params(copy,p.revision(),p.position(),p.start(),p.end(),phrase,old.id()).update();
        db.sql("insert into question_links values(?,?,?,?)")
            .params(copy,old.id(),old.original(),p.revision()).update();
        copyVotes(old.id(),copy);
        var copies=new java.util.HashMap<String,String>();
        for(String msg:db.sql("select id from messages where question_id=? and not exists(select 1 from suppressed where target=messages.id)").param(old.id()).query(String.class).list()) {
            String next=Library.id();
            db.sql("""
                insert into messages select ?,?,author,body,kind,pinned,best,created from messages where id=?
                """).params(next,copy,msg).update();
            db.sql("insert into notes select ?,body,created from notes where message_id=?").params(next,msg).update();
            db.sql("insert into message_links values(?,coalesce((select original_id from message_links where copy_id=?),?))")
                .params(next,msg,msg).update();
            copies.put(msg,next);
            copyVotes(msg,next);
        }
        // 返信に付いた回答を、元の質問への回答と区別したまま移す。
        for(var link:db.sql("""
            select d.answer_id,d.parent_id from direct_answers d join messages m on m.id=d.answer_id
            where m.question_id=?
            """).param(old.id()).query((rs,n)->new String[]{rs.getString(1),rs.getString(2)}).list()) {
            if(copies.containsKey(link[0])&&copies.containsKey(link[1]))
                db.sql("insert into direct_answers values(?,?)").params(copies.get(link[0]),copies.get(link[1])).update();
        }
        return copy;
    }

    private void copyVotes(String old,String next) {
        db.sql("insert into reactions select ?,username from reactions where target=?").params(next,old).update();
    }
}
