package jp.kotk.guide;

import java.security.Principal;
import java.util.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import static jp.kotk.guide.Library.*;

record Event(int revision,int position,String state) {}
record Progress(int positionNo,boolean done,boolean tried) {}
record Metric(int positionNo,String heading,int viewed,int completed,int retried,int asked) {
    public String rate(){return viewed==0?"—":Math.round(completed*100.0/viewed)+"%";}
    public String change(Metric prior) {
        if(prior==null || viewed==0 || prior.viewed()==0)return "";
        long difference=Math.round(100.0*completed/viewed)-Math.round(100.0*prior.completed()/prior.viewed());
        return difference==0?"変化なし":(difference>0?"+":"")+difference+"ポイント";
    }
}
@Controller
class Activity {
    private final JdbcClient db;
    private final Library library;
    private final Discussion talk;
    Activity(JdbcClient db,Library library,Discussion talk) {
        this.db=db;this.library=library;this.talk=talk;
    }
    List<Progress> progress(Guide g,String who) {
        return db.sql("""
            select position_no,done,tried from progress
            where guide_id=? and revision=? and username=?
            """).params(g.id(),g.revision(),who).query(Progress.class).list();
    }

    @PostMapping("/g/{id}/progress")
    @ResponseBody @Transactional
    void record(@PathVariable String id,@RequestBody Event e,Principal user) {
        String who=user.getName();
        db.sql("select username from members where username=? for update").param(who).query(String.class).single();
        Guide guide=library.find(id,who);
        require(guide.revision()==e.revision());
        String tools=db.sql("select tools from steps where guide_id=? and revision=? and position_no=?")
            .params(id,e.revision(),e.position()).query(String.class).optional().orElse(null);
        require(tools!=null);
        boolean check=StepTools.hasCheck(tools);
        require((check?List.of("seen","failed","passed","skipped","undo"):List.of("seen","done","undo")).contains(e.state()));
        var exists=db.sql("""
            select done from progress where guide_id=? and revision=? and position_no=? and username=?
            """).params(id,e.revision(),e.position(),who).query(Boolean.class).optional();
        if(exists.isEmpty())db.sql("insert into progress(guide_id,revision,position_no,username) values(?,?,?,?)")
            .params(id,e.revision(),e.position(),who).update();
        if(e.state().equals("seen")) {
            if(exists.isPresent())db.sql("""
                update progress set changed=current_timestamp
                where guide_id=? and revision=? and position_no=? and username=?
                """).params(id,e.revision(),e.position(),who).update();
            return;
        }
        boolean done=e.state().equals("passed")||e.state().equals("done");
        db.sql("""
            update progress set done=?, tried=case when ? then true else tried end, changed=current_timestamp
            where guide_id=? and revision=? and position_no=? and username=?
            """).params(done,check&&!done&&!e.state().equals("undo"),id,e.revision(),e.position(),who).update();
    }

    List<Metric> metrics(String id,int rev) {
        return db.sql("""
            select s.position_no,s.heading,count(p.username) viewed,
             sum(case when p.done then 1 else 0 end) completed,
             sum(case when p.done and p.tried then 1 else 0 end) retried,
             (select count(distinct q.author) from questions q
               where q.guide_id=s.guide_id and q.revision=s.revision and q.position_no=s.position_no
               and q.body<>'' and q.author<>g.author and not exists(select 1 from question_links l where l.copy_id=q.id)) asked
            from steps s join guides g on g.id=s.guide_id
            left join progress p on p.guide_id=s.guide_id and p.revision=s.revision
             and p.position_no=s.position_no and p.username<>g.author
            where s.guide_id=? and s.revision=?
            group by s.guide_id,s.revision,s.position_no,s.heading,g.author order by s.position_no
            """).params(id,rev).query(Metric.class).list();
    }

    @GetMapping("/stats/{id}")
    String stats(@PathVariable String id,Principal user,Model m,@RequestParam(required=false) Integer version) {
        Guide g=library.find(id,user.getName());
        library.owner(g,user.getName());
        int rev=version==null?g.revision():version;
        require(rev>0&&rev<=g.revision());
        m.addAttribute("who",user.getName());m.addAttribute("g",g);
        m.addAttribute("rev",rev);
        compare(m,metrics(id,rev),rev>1?metrics(id,rev-1):List.of());
        m.addAttribute("reason",db.sql("select reason from changes where guide_id=? and revision=?")
            .params(id,rev).query(String.class).optional().orElse(""));
        m.addAttribute("threads",talk.threads(id,rev,user.getName()));
        return "stats";
    }

    // 順番が変わっても両方の版に一度ずつ出る見出しだけを比べる。
    static void compare(Model m,List<Metric> rows,List<Metric> old) {
        Map<String,Metric> prior=new HashMap<>();
        for(Metric step:old) {
            String heading=step.heading();
            if(old.stream().filter(s->s.heading().equals(heading)).count()==1 &&
               rows.stream().filter(s->s.heading().equals(heading)).count()==1)prior.put(heading,step);
        }
        m.addAttribute("prior",prior);
        m.addAttribute("rows",rows);
        m.addAttribute("old",old);
    }
}
