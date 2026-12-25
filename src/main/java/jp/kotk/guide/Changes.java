package jp.kotk.guide;

import java.util.*;
import java.time.LocalDateTime;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

record Change(int revision,LocalDateTime published,String places,String reason,boolean minor) {}

@Service
class Changes {
    private final JdbcClient db;
    Changes(JdbcClient db) {this.db=db;}

    void add(String id,int revision,Form data,Guide previous,List<Step> before,List<Step> after) {
        String reason=data.reason()==null?"":data.reason().strip();
        Library.require(reason.length()<=240);
        List<String> changes=new ArrayList<>();
        if(previous==null) changes.add("ガイドを作成");
        else {
            if(!previous.title().equals(data.title())||!previous.summary().equals(data.summary())||
                !previous.topic().equals(data.topic()))changes.add("基本情報");
            if(!previous.accessMode().equals(data.accessMode()))changes.add("公開範囲");
            for(int i=0;i<Math.max(before.size(),after.size());i++){
                String name="手順"+(i+1);
                if(i>=before.size())changes.add(name+"を追加");
                else if(i>=after.size())changes.add(name+"を削除");
                else if(!before.get(i).equals(after.get(i)))changes.add(name);
            }
        }
        if(changes.isEmpty())changes.add("設定を更新");
        db.sql("insert into changes values(?,?,?,?,?)").params(id,revision,String.join("・",changes),reason,
            revision>1&&data.minor()).update();
    }

    List<Change> list(Guide g,List<Integer> allowed) {
        return db.sql("""
            select e.revision,e.published,coalesce(c.places,'ガイドを更新') places,
             coalesce(c.reason,'') reason,coalesce(c.minor,false) minor
            from editions e left join changes c on c.guide_id=e.guide_id and c.revision=e.revision
            where e.guide_id=? order by e.revision desc
            """).param(g.id()).query(Change.class).list().stream().filter(c->allowed.contains(c.revision())).toList();
    }
}
