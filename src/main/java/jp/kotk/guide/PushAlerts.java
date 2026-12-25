package jp.kotk.guide;

import java.security.Principal;
import java.time.*;
import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@EnableScheduling
class PushAlerts {
    private final JdbcClient db;
    private final WebPush push;
    private final Reminders reminders;
    private static final ZoneId JAPAN=ZoneId.of("Asia/Tokyo");

    PushAlerts(JdbcClient db, WebPush push, Reminders reminders) {
        this.db=db;
        this.push=push;
        this.reminders=reminders;
    }

    record Subscription(String name,String endpoint) {}

    @GetMapping("/push/key")
    Map<String,Object> key(Principal user) {
        int count=db.sql("select count(*) from push_devices where username=?")
            .param(user.getName()).query(Integer.class).single();
        return Map.of("key",push.publicKey(),"active",count>0);
    }

    @PostMapping("/push")
    @Transactional
    void update(Principal user,@RequestBody Subscription sub) {
        String name=user.getName();
        Library.require(name.equals(sub.name()) && sub.endpoint()!=null);
        db.sql("select username from members where username=? for update").param(name).query(String.class).single();
        db.sql("delete from push_devices where username=?").param(name).update();
        if(sub.endpoint().isEmpty())return;
        Library.require(!push.publicKey().isEmpty() && WebPush.allowed(sub.endpoint()));
        db.sql("insert into push_devices values(?,?)").params(name,sub.endpoint()).update();
    }

    @Scheduled(cron="${guide.push.cron:0 0 18 * * *}",zone="Asia/Tokyo")
    void daily() {
        if(push.publicKey().isEmpty())return;
        var devices=db.sql("""
            select username,endpoint from push_devices p
            where not exists(select 1 from suspended s where s.username=p.username)
            """).query((rs,n)->new Subscription(rs.getString(1),rs.getString(2))).list();
        for(var device:devices) {
            if(Thread.currentThread().isInterrupted())return;
            deliver(device,LocalDateTime.now(JAPAN));
        }
    }

    void deliver(Subscription device,LocalDateTime now) {
        if(!reminders.claim(device.name(),now))return;
        try {
            int result=push.send(device.endpoint());
            if(result==404||result==410)
                db.sql("delete from push_devices where username=? and endpoint=?")
                    .params(device.name(),device.endpoint()).update();
            else if(result/100!=2) failed();
        } catch(InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch(Exception error) {
            failed();
        }
    }

    private void failed() {
        System.getLogger("guide.push").log(System.Logger.Level.WARNING,"通知の配信に失敗しました。");
    }
}
