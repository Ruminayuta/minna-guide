package jp.kotk.guide;

import java.security.Principal;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;
import static jp.kotk.guide.Library.*;

record Flag(String target,String actor,String reason,String action,String author,String body) {}
record History(String actor,String target,String reason,String action,java.time.LocalDateTime created) {}

@Controller
class Moderation {
    private final JdbcClient db;
    private final Library library;

    Moderation(JdbcClient db,Library library) {
        this.db=db;this.library=library;
    }

    static boolean admin(Principal user) {
        return user instanceof Authentication auth && auth.getAuthorities().stream()
            .anyMatch(a->a.getAuthority().equals("ROLE_ADMIN"));
    }

    void audit(String actor,String target,String reason,String action) {
        require(valid(reason,240));
        db.sql("insert into moderation_log(actor,target,reason,action) values(?,?,?,?)")
            .params(actor,target,reason.strip(),action).update();
    }

    @PostMapping("/g/{id}/flag")
    @Transactional @ResponseBody
    void flag(@PathVariable String id,@RequestBody Flag flag,Principal user) {
        String who=user.getName();
        Guide guide=library.find(id,who);
        boolean pause="pause".equals(flag.action());
        require(pause||"report".equals(flag.action()));
        if(pause)library.owner(guide,who);
        String target=flag.target();
        require(valid(target,36)&&valid(flag.reason(),240));
        int revision=db.sql("select revision from posts where guide_id=? and id=?")
            .params(id,target).query(Integer.class).optional().orElseThrow(()->new ResponseStatusException(NOT_FOUND));
        library.edition(guide,revision,who);
        db.sql("select username from members where username=? for update").param(who).query(String.class).single();
        if(db.sql("select count(*) from flags where target=? and actor=? and action=?")
            .params(target,who,flag.action()).query(Integer.class).single()>0)return;
        if(pause&&db.sql("select count(*) from suppressed where target=?").param(target).query(Integer.class).single()==0)
            db.sql("insert into suppressed values(?)").param(target).update();
        db.sql("insert into flags values(?,?,?,?)").params(target,who,flag.reason().strip(),flag.action()).update();
        audit(who,target,flag.reason(),pause?"一時非表示":"通報");
    }

    @GetMapping("/admin")
    String dashboard(Principal user,Model m) {
        m.addAttribute("who",user.getName());
        m.addAttribute("flags",db.sql("""
            select f.*,p.author,p.body from flags f join posts p on f.target=p.id
            order by f.action,f.target
            """).query(Flag.class).list());
        m.addAttribute("log",db.sql("select * from moderation_log order by created desc limit 100").query(History.class).list());
        m.addAttribute("inactive",db.sql("select username from suspended").query(String.class).list());
        return "admin";
    }

    @PostMapping("/admin")
    @Transactional
    String review(Principal user,@RequestParam String target,@RequestParam String reason,@RequestParam String action) {
        String who=user.getName();
        require(valid(reason,240));
        if(action.equals("resume")) {
            require(db.sql("delete from suspended where username=?").param(target).update()==1);
            audit(who,target,reason,"停止解除");
        } else {
            String author=db.sql("""
                select author from posts where id=? and exists(select 1 from flags where target=?)
                """).params(target,target).query(String.class).optional().orElseThrow(()->new ResponseStatusException(CONFLICT));
            switch(action) {
                case "suspend" -> {
                    require(!author.equals(who));
                    if(db.sql("select count(*) from suspended where username=?").param(author).query(Integer.class).single()==0)
                        db.sql("insert into suspended values(?)").param(author).update();
                    audit(who,author,reason,"利用停止");
                    return "redirect:/admin";
                }
                case "remove" -> {
                    if(db.sql("select count(*) from suppressed where target=?").param(target).query(Integer.class).single()==0)
                        db.sql("insert into suppressed values(?)").param(target).update();
                    audit(who,target,reason,"削除（記録を保持）");
                }
                case "restore" -> {
                    // 本人が取り消した回答は、通報の解除後も表示しない。
                    db.sql("delete from suppressed where target=? and not exists(select 1 from messages where id=? and body='')")
                        .params(target,target).update();
                    audit(who,target,reason,"表示を許可");
                }
                default -> require(false);
            }
            db.sql("delete from flags where target=?").param(target).update();
        }
        return "redirect:/admin";
    }
}
