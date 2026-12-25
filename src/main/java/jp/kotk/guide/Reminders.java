package jp.kotk.guide;

import java.security.Principal;
import java.time.*;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

record Pending(String guideId,String title,String id,String phrase,String body) {}

@Controller
class Reminders {
    private final JdbcClient db;
    Reminders(JdbcClient db){this.db=db;}

    List<Pending> waiting(String author) {
        return db.sql("""
            select g.id guide_id,g.title,q.id,q.phrase,q.body from guides g
            join questions q on q.guide_id=g.id and q.revision=g.revision
            where g.author=:name and g.access_mode<>'TRASH' and q.author<>:name and q.body<>''
            and not exists(select 1 from suppressed where target=q.id)
            and not exists(select 1 from blocks where (username=:name and blocked=q.author)
              or (username=q.author and blocked=:name))
            and not exists(select 1 from messages m where m.question_id=q.id and m.kind='ANSWER'
              and not exists(select 1 from direct_answers d where d.answer_id=m.id)
              and not exists(select 1 from suppressed where target=m.id))
            order by q.created
            """).param("name",author).query(Pending.class).list();
    }

    @GetMapping("/waiting")
    String open(Principal user) {
        var list=waiting(user.getName());
        if(list.size()!=1)return "redirect:/mine#waiting";
        var item=list.getFirst();
        return "redirect:/g/"+item.guideId()+"#q-"+item.id();
    }

    record Request(String name) {}

    @PostMapping("/remind")
    @ResponseBody @Transactional
    boolean remind(Principal user,@RequestBody Request request) {
        String name=request.name();
        if(!user.getName().equals(name))return false;
        if(db.sql("select count(*) from push_devices where username=?").param(name).query(Integer.class).single()>0)
            return false;
        return claim(name,LocalDateTime.now(ZoneId.of("Asia/Tokyo")));
    }

    @Transactional
    public boolean claim(String name,LocalDateTime now) {
        if(now.getHour()<9||now.getHour()>=21)return false;
        db.sql("select username from members where username=? for update").param(name).query(String.class).single();
        var day=now.toLocalDate();
        var last=db.sql("select last_day_sent from reminders where username=?").param(name).query(LocalDate.class).optional();
        if(last.filter(d->!d.isBefore(day)).isPresent()||waiting(name).isEmpty())return false;
        if(last.isEmpty())db.sql("insert into reminders values(?,?)").params(name,day).update();
        else db.sql("update reminders set last_day_sent=? where username=?").params(day,name).update();
        return true;
    }
}
