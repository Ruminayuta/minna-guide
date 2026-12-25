package jp.kotk.guide;

import java.security.Principal;
import java.util.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;
import static jp.kotk.guide.Library.*;

@Controller
class Pages {
    @org.springframework.beans.factory.annotation.Value("${guide.demo:false}")
    private boolean demo;
    private final Library library;
    private final Reminders reminders;
    record Hidden(String id,String title,int revision,int positionNo) {}
    private final JdbcClient db;
    private final Discussion talk;
    private final Transfers transfers;
    private final Activity activity;
    private final Community people;
    private final Sharing sharing;
    private final Changes changes;
    Pages(Reminders reminders,Library library, Discussion talk, JdbcClient db, Transfers transfers,Activity activity,Community people,Sharing sharing,Changes changes) {
        this.reminders=reminders;this.sharing=sharing;this.changes=changes;
        this.people=people;
        this.activity=activity;
        this.transfers=transfers;
        this.library=library;
        this.db=db;
        this.talk=talk;
    }

    @ModelAttribute
    void shared(Model model, Principal user) {
        model.addAttribute("who",viewer(user));
        model.addAttribute("topics",TOPICS);
    }

    @GetMapping("/")
    String home(Principal user,@RequestParam(defaultValue="") String q,@RequestParam(defaultValue="") String topic,Model m) {
        m.addAttribute("showExample",demo);
        require(q.length()<=100);
        m.addAttribute("guides", library.search(q.strip(),topic,"",viewer(user)));
        m.addAttribute("q",q.strip());
        m.addAttribute("topic",topic);
        return "home";
    }

    @GetMapping("/example/impact")
    String example(@RequestParam(defaultValue="2") int version,Model m) {
        if(!demo)throw new ResponseStatusException(NOT_FOUND);
        require(version==1||version==2);
        var before=List.of(new Metric(1,"材料をそろえる",20,18,0,1),
            new Metric(2,"玉ねぎを炒める",20,11,0,7),new Metric(3,"野菜を煮込む",12,10,0,1));
        var after=List.of(new Metric(1,"材料をそろえる",25,23,0,1),
            new Metric(2,"玉ねぎを炒める",25,21,0,2),new Metric(3,"野菜を煮込む",20,16,0,2));
        Activity.compare(m,version==2?after:before,version==2?before:List.of());
        m.addAttribute("g",new Guide("example","","玉ねぎたっぷりのカレー","料理","","PUBLIC",2,0));
        m.addAttribute("threads",List.of());
        m.addAttribute("example",true);
        m.addAttribute("rev",version);
        m.addAttribute("reason",version==2?"「しんなり」の目安が分からないという質問から、玉ねぎの状態を選べるようにしました。":"");
        return "stats";
    }

    @GetMapping("/mine")
    String mine(Principal user,Model m) {
        m.addAttribute("trash",db.sql(SELECT+" where g.author=? and g.access_mode='TRASH' order by g.updated desc")
            .param(user.getName()).query(Guide.class).list());
        m.addAttribute("guides",library.search("","",user.getName()));
        m.addAttribute("admin",Moderation.admin(user));
        people.shelf(user.getName(),m);
        m.addAttribute("waiting",reminders.waiting(user.getName()));
        m.addAttribute("hidden",db.sql("""
            select h.message_id id,g.title,q.revision,q.position_no from hidden_messages h
            join messages msg on msg.id=h.message_id join questions q on q.id=msg.question_id
            join guides g on g.id=q.guide_id
            where h.username=:who and
            """+Community.VISIBLE+" order by msg.created desc").param("who",user.getName()).query(Hidden.class).list());
        m.addAttribute("mine",true);
        return "home";
    }

    @GetMapping("/u/{name}")
    String profile(@PathVariable String name,Principal user,Model m) {
        people.profile(name,viewer(user),m);
        return "profile";
    }

    @PostMapping("/g/{id}/trash")
    @Transactional
    String trash(@PathVariable String id,@RequestParam int revision,Principal user) {
        String who=user.getName();
        db.sql("select username from members where username=? for update").param(who).query(String.class).single();
        library.owner(library.find(id,who),who);
        int changed=db.sql("update guides set access_mode='TRASH',updated=current_timestamp where id=? and author=? and revision=? and access_mode<>'TRASH'")
            .params(id,who,revision).update();
        if(changed!=1)throw new ResponseStatusException(CONFLICT);
        sharing.refresh(id,"TRASH",revision);
        db.sql("delete from invitations where guide_id=?").param(id).update();
        return "redirect:/mine";
    }

    @PostMapping("/g/{id}/recover")
    @Transactional
    String recover(@PathVariable String id,Principal user) {
        String who=user.getName();
        db.sql("select username from members where username=? for update").param(who).query(String.class).single();
        int changed=db.sql("update guides set access_mode='PRIVATE',updated=current_timestamp where id=? and author=? and access_mode='TRASH'")
            .params(id,user.getName()).update();
        if(changed!=1)throw new ResponseStatusException(NOT_FOUND);
        // 本文は残し、公開範囲と招待先だけを初期化する。古いタブからの保存も拒否する。
        String content=db.sql("select content from drafts where username=? and draft_key=?")
            .params(who,id).query(String.class).optional().orElse("{}");
        try {
            var draft=new com.fasterxml.jackson.databind.ObjectMapper().readTree(content);
            if(draft instanceof com.fasterxml.jackson.databind.node.ObjectNode obj)
                content=obj.put("accessMode","PRIVATE").put("guests","").toString();
            else content="{}";
        } catch(com.fasterxml.jackson.core.JsonProcessingException invalid) {
            throw new ResponseStatusException(CONFLICT);
        }
        db.sql("delete from drafts where username=? and draft_key=?").params(who,id).update();
        db.sql("insert into drafts(username,draft_key,content,stamp) values(?,?,?,?)")
            .params(who,id,content,Library.id()).update();
        return "redirect:/g/{id}";
    }

    @PostMapping("/mine/notice/{id}/remove")
    String removeNotice(@PathVariable String id,Principal user) {
        db.sql("delete from notices where recipient=? and id=?").params(user.getName(),id).update();
        return "redirect:/mine";
    }

    @PostMapping("/mine/recent/{id}/remove")
    String removeRecent(@PathVariable String id,@RequestParam int revision,@RequestParam int position,Principal user) {
        db.sql("delete from progress where username=? and guide_id=? and revision=? and position_no=?")
            .params(user.getName(),id,revision,position).update();
        return "redirect:/mine";
    }

    @PostMapping("/restore")
    String restore(@RequestParam String message,Principal user) {
        db.sql("delete from hidden_messages where username=? and message_id=?").params(user.getName(),message).update();
        return "redirect:/mine";
    }

    @PostMapping("/bio")
    @Transactional
    String bio(@RequestParam String bio,Principal user) {
        require(bio.length()<=280);
        db.sql("delete from profiles where username=?").param(user.getName()).update();
        db.sql("insert into profiles values(?,?)").params(user.getName(),bio.strip()).update();
        return "redirect:/u/"+org.springframework.web.util.UriUtils.encodePathSegment(user.getName(),java.nio.charset.StandardCharsets.UTF_8);
    }

    @PostMapping("/u/{name}")
    String relation(@PathVariable String name,@RequestParam String action,Principal user) {
        people.relation(user.getName(),name,action);
        return "redirect:/u/{name}";
    }

    @PostMapping(value="/star/{id}",params="inline")
    @ResponseBody
    Map<String,Boolean> starInline(@PathVariable String id,@RequestParam boolean add,Principal user) {
        star(id,add,user);
        return Map.of("starred",people.favorite(user.getName(),id));
    }

    @PostMapping("/star/{id}")
    String star(@PathVariable String id,@RequestParam boolean add,Principal user) {
        library.find(id,user.getName());
        people.favorite(user.getName(),id,add);
        return "redirect:/g/{id}";
    }

    @GetMapping({"/write","/edit/{key}"})
    String editor(@PathVariable(required=false) String key,Principal user,Model m) {
        if (key==null) key="new";
        int revision=0;
        if (!key.equals("new")) {
            Guide g=library.find(key,user.getName());
            library.owner(g,user.getName());
            m.addAttribute("published",library.form(g));
            revision=g.revision();
        }
        if(user!=null)db.sql("select content,stamp from drafts where username=? and draft_key=?")
            .params(user.getName(),key).query((rs,i)->List.of(rs.getString(1),rs.getString(2)))
            .optional().ifPresent(d->{m.addAttribute("draft",d.get(0));m.addAttribute("stamp",d.get(1));});
        m.addAttribute("key",key);
        m.addAttribute("rev",revision);
        return "editor";
    }

    @PostMapping("/draft/{key}")
    @ResponseBody @Transactional
    Map<String,String> draft(@PathVariable String key,@RequestBody String content,Principal user,
                              @RequestParam(defaultValue="") String stamp) {
        checkDraft(user.getName(),key,stamp);
        String next=id();
        require(content.length()<=3000000);
        if (!key.equals("new")) library.owner(library.find(key,user.getName()),user.getName());
        db.sql("delete from drafts where username=? and draft_key=?").params(user.getName(),key).update();
        db.sql("insert into drafts(username,draft_key,content,stamp) values(?,?,?,?)")
            .params(user.getName(),key,content,next).update();
        return Map.of("stamp",next);
    }

    @PostMapping("/draft/{key}/discard")
    @ResponseBody @Transactional
    void discard(@PathVariable String key,@RequestParam String stamp,Principal user) {
        checkDraft(user.getName(),key,stamp);
        db.sql("delete from drafts where username=? and draft_key=?").params(user.getName(),key).update();
    }

    private void checkDraft(String who,String key,String stamp) {
        db.sql("select username from members where username=? for update").param(who).query(String.class).single();
        String current=db.sql("select stamp from drafts where username=? and draft_key=?")
            .params(who,key).query(String.class).optional().orElse("");
        if(!current.equals(stamp))throw new ResponseStatusException(CONFLICT);
    }

    @PostMapping("/publish/{key}")
    @ResponseBody @Transactional
    Map<String,String> publish(@PathVariable String key,@RequestBody Form data,Principal user,
                               @RequestParam(defaultValue="") String stamp) {
        checkDraft(user.getName(),key,stamp);
        return Map.of("id",library.save(key,user.getName(),data));
    }

    @GetMapping("/s/{token}")
    String open(@PathVariable String token,Principal user,jakarta.servlet.http.HttpSession session) {
        return "redirect:/g/"+sharing.open(token,viewer(user),session);
    }

    @GetMapping("/g/{id}")
    String read(@PathVariable String id,@RequestParam(required=false) Integer version, Principal user,Model m) {
        String who=viewer(user);
        Guide guide=library.find(id,who);
        int rev=version==null?guide.revision():version;
        if (rev<1 || rev>guide.revision()) throw new ResponseStatusException(NOT_FOUND);
        Guide edition=library.edition(guide,rev,who);
        if (guide.author().equals(who) && rev==guide.revision() && rev>1)
            m.addAttribute("previous",transfers.available(guide));
        m.addAttribute("guide",edition);
        m.addAttribute("track",talk.track(edition));
        m.addAttribute("latest",guide.revision());
        var versions=library.history(guide,who);
        m.addAttribute("history",versions);
        m.addAttribute("changes",changes.list(guide,versions));
        if(guide.author().equals(who)&&guide.accessMode().equals("LINK"))
            m.addAttribute("share",sharing.token(id));
        m.addAttribute("rev",rev);
        m.addAttribute("steps",library.steps(id,rev));
        m.addAttribute("threads",talk.threads(id,rev,who));
        m.addAttribute("star",people.favorite(who,id));
        m.addAttribute("progress",activity.progress(edition,who));
        m.addAttribute("liked",talk.liked(id,who));
        return "reader";
    }
}
