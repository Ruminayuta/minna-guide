package jp.kotk.guide;

import jakarta.servlet.http.HttpSession;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.NOT_FOUND;

@Service
class Sharing {
    private final JdbcClient db;
    Sharing(JdbcClient db) {this.db=db;}

    @org.springframework.context.event.EventListener(org.springframework.boot.context.event.ApplicationReadyEvent.class)
    @Transactional
    public void upgrade() {
        db.sql("select id,revision from guides where access_mode='LINK' and id not in(select guide_id from share_links)")
            .query((rs,n)->new Object[]{rs.getString(1),rs.getInt(2)}).list()
            .forEach(row->refresh((String)row[0],"LINK",(int)row[1]));
    }

    void refresh(String id,String mode,int revision) {
        if("LINK".equals(mode)) {
            if(token(id)==null)db.sql("insert into share_links values(?,?,?)")
                .params(id,Library.id(),revision).update();
        } else {
            db.sql("delete from link_readers where guide_id=?").param(id).update();
            db.sql("delete from share_links where guide_id=?").param(id).update();
        }
    }

    String token(String id) {
        return db.sql("select token from share_links where guide_id=?").param(id).query(String.class).optional().orElse(null);
    }

    @Transactional
    public String open(String token,String who,HttpSession session) {
        String id=db.sql("select guide_id from share_links where token=? for update")
            .param(token).query(String.class).optional().orElseThrow(()->new ResponseStatusException(NOT_FOUND));
        if(!who.isEmpty()&&!registered(id,who))
            db.sql("insert into link_readers values(?,?)").params(id,who).update();
        session.setAttribute("link:"+id,token);
        return id;
    }

    boolean registered(String id,String who) {
        return db.sql("select count(*) from link_readers where guide_id=? and username=?")
            .params(id,who).query(Integer.class).single()>0;
    }

    void check(Guide g,String who) {
        if(!"LINK".equals(g.accessMode())||g.author().equals(who)||registered(g.id(),who))return;
        if(RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes context){
            HttpSession session=context.getRequest().getSession(false);
            if(session!=null && session.getAttribute("link:"+g.id()) instanceof String key && key.equals(token(g.id())))return;
        }
        throw new ResponseStatusException(NOT_FOUND);
    }
}
