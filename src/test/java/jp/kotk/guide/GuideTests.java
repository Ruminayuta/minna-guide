package jp.kotk.guide;

import java.security.Principal;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:tests;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE","guide.samples=false"})
@AutoConfigureMockMvc
@Transactional
class GuideTests {
    // 検証用スクリプトだけが、一時PostgreSQLのポートを指定する。
    @org.springframework.test.context.DynamicPropertySource
    static void testDatabase(org.springframework.test.context.DynamicPropertyRegistry settings) {
        String port = System.getenv("GUIDE_TEST_PG_PORT");
        if (port == null) return;
        String url = "jdbc:postgresql://127.0.0.1:" + Integer.parseInt(port) + "/guide_test";
        settings.add("spring.datasource.url", () -> url);
        settings.add("spring.datasource.username", () -> "guide_lab");
        settings.add("spring.datasource.password", () -> System.getenv("PGPASSWORD"));
    }

    @Autowired Library library;
    @Autowired Discussion talk;
    @Autowired JdbcClient db;
    @Autowired MockMvc mvc;
    final Principal reader=()->"reader";
    final Principal owner=()->"author";

    @BeforeEach void prepare() {
        for(String name:List.of("author","reader","other"))
            db.sql("insert into members values(?,'disabled')").param(name).update();
    }

    Form form(String mode,int rev) {
        return new Form("動作確認","料理","サンプル",mode,"reader",rev,
            List.of(new Step(1,"手順","赤い花と赤い花",5)));
    }
    String create(String mode) {return library.save("new","author",form(mode,0));}
    Post action(String op,String id) {return new Post(op,id,"内容",1,1,4,6);}

    @Test void guidesCanBeFilteredByNewTopics() {
        create("PUBLIC");
        for(String topic:List.of("仕事・就活","趣味・DIY","スポーツ・運動")) {
            String id=library.save("new","author",new Form("確認",topic,"","PUBLIC","",0,form("PUBLIC",0).steps()));
            var results=library.search("",topic,"");
            assertEquals(1,results.size());
            assertEquals(id,results.getFirst().id());
        }
    }

    @Test void accessAndSearch() throws Exception {
        String hidden=create("PRIVATE"),link=create("LINK"),invite=create("INVITE");
        create("PUBLIC");
        assertEquals(1,library.search("花","","").size());
        assertEquals(1,library.search("","","reader").size());
        mvc.perform(get("/g/"+hidden)).andExpect(status().isNotFound());
        mvc.perform(get("/g/"+link)).andExpect(status().isNotFound());
        var session=new org.springframework.mock.web.MockHttpSession();
        mvc.perform(get("/s/"+sharing.token(link)).session(session)).andExpect(status().is3xxRedirection());
        mvc.perform(get("/g/"+link).session(session)).andExpect(status().isOk());
        mvc.perform(get("/g/"+invite).with(user("other"))).andExpect(status().isNotFound());
        mvc.perform(get("/g/"+invite).with(user("reader"))).andExpect(status().isOk());
        mvc.perform(get("/edit/"+link).session(session).with(user("reader"))).andExpect(status().isForbidden());
        mvc.perform(post("/g/"+link+"/post").with(user("reader"))).andExpect(status().isForbidden());
        mvc.perform(get("/")).andExpect(status().isOk());
        mvc.perform(get("/mine").with(user("author"))).andExpect(status().isOk());
        mvc.perform(get("/write")).andExpect(status().isOk());
    }

    @Test void onlyAnswererCanWithdrawAcrossRevisions() {
        String id=create("PUBLIC");
        String q=talk.post(id,action("ask",""),owner).get("id");
        String answer=talk.post(id,action("ANSWER",q),reader).get("id");
        String reply=talk.post(id,action("REPLY",q),reader).get("id");
        talk.post(id,action("adopt",answer),owner);
        talk.post(id,action("pin",answer),owner);
        talk.post(id,action("best",answer),owner);
        talk.post(id,action("vote",answer),owner);
        library.save(id,"author",form("PUBLIC",1));
        talk.post(id,new Post("transfer",q,"",2,1,0,2),owner);
        talk.post(id,action("withdraw",answer),reader);
        for(int rev:List.of(1,2)) {
            var messages=talk.threads(id,rev,"author").getFirst().messages();
            assertEquals(1,messages.size());
            assertEquals("REPLY",messages.getFirst().kind());
        }
        assertEquals(0,db.sql("select count(*) from notes where message_id=?").param(answer).query(Integer.class).single());
        assertFalse(talk.liked(answer,"author"));
        talk.post(id,action("withdraw",reply),reader);
        assertTrue(talk.threads(id,2,"author").getFirst().messages().isEmpty());
    }

    @Test void withdrawalKeepsOtherPeoplesPosts() {
        String id=create("PUBLIC");
        String q=talk.post(id,action("ask",""),reader).get("id");
        String reply=talk.post(id,action("REPLY",q),owner).get("id");
        talk.post(id,action("withdraw",q),reader);
        var thread=talk.threads(id,1,"author").getFirst();
        assertEquals("",thread.question().body());
        assertEquals(reply,thread.messages().getFirst().id());
        talk.post(id,action("withdraw",reply),owner);
        assertTrue(talk.threads(id,1,"reader").isEmpty());
    }

    @Test void withdrawReplyAlsoClearsForkText() {
        String id=create("PUBLIC");
        String q=talk.post(id,action("ask",""),owner).get("id");
        String reply=talk.post(id,action("REPLY",q),reader).get("id");
        String fork=talk.post(id,action("directSplit",reply),owner).get("id");
        talk.post(id,action("withdraw",reply),reader);
        var thread=talk.threads(id,1,"reader").stream().filter(t->fork.equals(t.question().id())).findFirst().orElseThrow();
        assertEquals("",thread.question().body());
        assertEquals("ANSWER",thread.messages().getFirst().kind());
    }

    @Test void ownerCannotWithdrawReaderQuestionOrReply() {
        String id=create("PUBLIC");
        String q=talk.post(id,action("ask",""),reader).get("id");
        String reply=talk.post(id,action("REPLY",q),reader).get("id");
        for(String target:List.of(q,reply))
            assertThrows(ResponseStatusException.class,()->talk.post(id,action("withdraw",target),owner));
        assertEquals("内容",talk.threads(id,1,"reader").getFirst().question().body());
        assertEquals(reply,talk.threads(id,1,"reader").getFirst().messages().getFirst().id());
    }

    @Test void guideOwnerCannotWithdrawAnotherMembersAnswer() {
        String id=create("PUBLIC");
        String q=talk.post(id,action("ask",""),owner).get("id");
        String answer=talk.post(id,action("ANSWER",q),reader).get("id");
        assertThrows(ResponseStatusException.class,()->talk.post(id,action("withdraw",answer),owner));
        assertEquals(answer,talk.threads(id,1,"reader").getFirst().messages().getFirst().id());
    }

    @Test void recoveredDraftKeepsTextButForgetsSharingAndOldTabs() throws Exception {
        String id=create("INVITE");
        String content="""
            {"title":"編集中","accessMode":"PUBLIC","guests":"reader","revision":1}
            """;
        db.sql("insert into drafts(username,draft_key,content,stamp) values(?,?,?,?)")
            .params("author",id,content,"before").update();
        mvc.perform(post("/g/"+id+"/trash").param("revision","1").with(user("author")).with(csrf())).andExpect(status().is3xxRedirection());
        mvc.perform(post("/g/"+id+"/recover").with(user("author")).with(csrf())).andExpect(status().is3xxRedirection());
        var saved=db.sql("select content from drafts where draft_key=?").param(id).query(String.class).single();
        var draft=new com.fasterxml.jackson.databind.ObjectMapper().readTree(saved);
        assertEquals("編集中",draft.get("title").asText());
        assertEquals("PRIVATE",draft.get("accessMode").asText());
        assertEquals("",draft.get("guests").asText());
        mvc.perform(post("/draft/"+id).param("stamp","before").contentType("application/json").content(content)
            .with(user("author")).with(csrf())).andExpect(status().isConflict());
    }

    @Test void reactionsReturnCurrentCountAndState() throws Exception {
        String id=create("PUBLIC");
        String q=talk.post(id,action("ask",""),reader).get("id");
        String reply=talk.post(id,action("REPLY",q),owner).get("id");
        for(String target:List.of(id,q,reply)) {
            assertEquals(Map.of("id",target,"votes","1","voted","true"),talk.post(id,action("vote",target),reader));
            assertEquals(Map.of("id",target,"votes","0","voted","false"),talk.post(id,action("vote",target),reader));
        }
        mvc.perform(post("/star/"+id).param("inline","1").param("add","true").with(user("reader")).with(csrf()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.starred").value(true));
    }

    @Test void onlyOwnerCanTrashAndRecoverPrivately() throws Exception {
        String id=create("PUBLIC"),url="/g/"+id;
        mvc.perform(post(url+"/trash").param("revision","1").with(user("reader")).with(csrf())).andExpect(status().isForbidden());
        mvc.perform(post(url+"/trash").param("revision","2").with(user("author")).with(csrf())).andExpect(status().isConflict());
        mvc.perform(post(url+"/trash").param("revision","1").with(user("author")).with(csrf())).andExpect(redirectedUrl("/mine"));
        assertTrue(library.search("","","author").isEmpty());
        mvc.perform(get(url).with(user("author"))).andExpect(status().isNotFound());
        mvc.perform(get("/mine").with(user("author"))).andExpect(status().isOk());
        mvc.perform(post(url+"/recover").with(user("reader")).with(csrf())).andExpect(status().isNotFound());
        mvc.perform(post(url+"/recover").with(user("author")).with(csrf())).andExpect(redirectedUrl(url));
        assertEquals("PRIVATE",library.find(id,"author").accessMode());
        mvc.perform(get(url).with(user("reader"))).andExpect(status().isNotFound());
    }

    @Test void trashRevokesSharedLink() throws Exception {
        String id=create("LINK");
        assertNotNull(sharing.token(id));
        mvc.perform(post("/g/"+id+"/trash").param("revision","1").with(user("author")).with(csrf())).andExpect(status().is3xxRedirection());
        assertNull(sharing.token(id));
    }

    @Test void anchoredQuestionAndAdoption() {
        String id=create("PUBLIC");
        String q=talk.post(id,action("ask",""),reader).get("id");
        String m=talk.post(id,action("ANSWER",q),owner).get("id");
        talk.post(id,action("pin",m),owner);
        talk.post(id,action("best",m),reader);
        talk.post(id,action("adopt",m),owner);
        talk.post(id,action("vote",q),owner);
        var thread=talk.threads(id,1,"author").getFirst();
        assertEquals("赤い",thread.question().phrase());
        assertEquals(4,thread.question().startAt());
        assertTrue(thread.question().voted());
        var msg=thread.messages().getFirst();
        assertTrue(msg.best()&&msg.pinned());
        assertEquals("内容",msg.note());
        assertEquals(1,library.search("内容","","").size());
        library.save(id,"author",form("PRIVATE",1));
        assertEquals(1,talk.threads(id,1,"author").size());
        assertTrue(talk.threads(id,2,"author").isEmpty());
        assertTrue(library.search("内容","","").isEmpty());
        assertThrows(ResponseStatusException.class,()->library.save(id,"author",form("PUBLIC",1)));
    }

    @Test void denyCrossGuideChanges() {
        String id=create("PUBLIC"),other=create("PUBLIC");
        String q=talk.post(id,action("ask",""),reader).get("id");
        String m=talk.post(id,action("ANSWER",q),owner).get("id");
        assertThrows(ResponseStatusException.class,()->talk.post(other,action("adopt",m),owner));
    }

    @Test void denyReaderPin() {
        String id=create("PUBLIC");
        String q=talk.post(id,action("ask",""),reader).get("id");
        String m=talk.post(id,action("ANSWER",q),owner).get("id");
        assertThrows(ResponseStatusException.class,()->talk.post(id,action("pin",m),reader));
    }

    @Test void privateHistoryStaysPrivate() throws Exception {
        String id=create("PRIVATE");
        library.save(id,"author",form("PUBLIC",1));
        mvc.perform(get("/g/"+id+"?version=1")).andExpect(status().isNotFound());
        mvc.perform(get("/g/"+id+"?version=1").with(user("author"))).andExpect(status().isOk());
        assertEquals(List.of(2),library.history(library.find(id,""),""));
    }

    @Test void invitedHistoryStaysRestricted() {
        String id=create("INVITE");
        library.save(id,"author",form("PUBLIC",1));
        Guide g=library.find(id,"");
        assertEquals(List.of(2),library.history(g,"other"));
        assertEquals(List.of(2,1),library.history(g,"reader"));
    }

    @Test void answerStatsIgnoreRepliesAndRecentQuestions() {
        String id=create("PUBLIC");
        for(int i=0;i<6;i++) {
            var q=talk.post(id,action("ask",""),reader).get("id");
            if(i<5) db.sql("update questions set created=? where id=?")
                .params(java.time.LocalDateTime.now().minusDays(9),q).update();
            var m=talk.post(id,action(i==0?"REPLY":"ANSWER",q),owner).get("id");
            if(i<4) db.sql("update messages set created=? where id=?")
                .params(java.time.LocalDateTime.now().minusDays(5),m).update();
        }
        assertTrue(talk.track(library.find(id,"")).contains("直近5件のうち、作成者が7日以内に回答した質問は3件"));
    }

    @Test void transferKeepsOriginalAndPreventsDuplicates() {
        String id=create("PUBLIC");
        String q=talk.post(id,action("ask",""),reader).get("id");
        String m=talk.post(id,action("ANSWER",q),owner).get("id");
        talk.post(id,action("adopt",m),owner);
        talk.post(id,action("vote",q),reader);
        library.save(id,"author",form("PUBLIC",1));
        Post copy=new Post("transfer",q,"",2,1,0,2);
        talk.post(id,copy,owner);
        var old=talk.threads(id,1,"reader").getFirst();
        var current=talk.threads(id,2,"reader").getFirst();
        assertEquals(4,old.question().startAt());
        assertEquals(0,current.question().startAt());
        assertEquals("内容",current.messages().getFirst().note());
        assertTrue(current.question().voted());
        assertThrows(ResponseStatusException.class,()->talk.post(id,copy,owner));
    }

    @Test void cannotCopyPrivateQuestionToPublicGuide() {
        String id=create("PRIVATE");
        String q=talk.post(id,action("ask",""),owner).get("id");
        library.save(id,"author",form("PUBLIC",1));
        assertThrows(ResponseStatusException.class,()->talk.post(id,new Post("transfer",q,"",2,1,0,2),owner));
    }

    @Test void toolRoundTrip() {
        String tools="""
            [{"type":"share","title":"割り勘","total":"1000","size":"3","round":"up","rows":[]}]
            """;
        String id=library.save("new","author",new Form("旅費","お出かけ","","PUBLIC","",0,
            List.of(new Step(1,"確認","確認する",0,tools))));
        assertTrue(library.steps(id,1).getFirst().tools().contains("割り勘"));
        assertThrows(ResponseStatusException.class,()->StepTools.validate(tools.replace("share","arbitrary")));
        assertThrows(ResponseStatusException.class,()->StepTools.validate(tools.replace("\"3\"","\"0\"")));
    }

    @Autowired Activity activity;

    @Test void revisitingUpdatesTimeWithoutResettingProgress() {
        String id=create("PUBLIC");
        activity.record(id,new Event(1,1,"done"),reader);
        db.sql("update progress set changed=timestamp '2000-01-01 00:00:00' where guide_id=?").param(id).update();
        activity.record(id,new Event(1,1,"seen"),reader);
        assertEquals(1,db.sql("select count(*) from progress where guide_id=? and done and changed>timestamp '2000-01-01 00:00:00'")
            .param(id).query(Integer.class).single());
    }

    @Test void canUndoPassedCheck() {
        String id=create("PUBLIC");
        db.sql("update steps set tools=? where guide_id=?").params("[{\"type\":\"check\"}]",id).update();
        Guide guide=library.find(id,"reader");
        activity.record(id,new Event(1,1,"passed"),reader);
        assertTrue(activity.progress(guide,"reader").getFirst().done());
        activity.record(id,new Event(1,1,"undo"),reader);
        assertEquals(new Progress(1,false,false),activity.progress(guide,"reader").getFirst());
    }

    @Test void progressIsPerMemberAndVersion() throws Exception {
        String id=create("PUBLIC");
        activity.record(id,new Event(1,1,"done"),owner);
        activity.record(id,new Event(1,1,"seen"),reader);
        activity.record(id,new Event(1,1,"done"),reader);
        activity.record(id,new Event(1,1,"seen"),reader);
        Metric m=activity.metrics(id,1).getFirst();
        assertEquals(1,m.viewed());assertEquals("100%",m.rate());
        mvc.perform(get("/stats/"+id).with(user("reader"))).andExpect(status().isForbidden());
        library.save(id,"author",form("PUBLIC",1));
        assertEquals("—",activity.metrics(id,2).getFirst().rate());
    }

    @Autowired Community community;

    @Test void feedAndPrivacy() throws Exception {
        community.relation("reader","author","follow");
        String id=create("PUBLIC");
        community.favorite("reader",id,true);
        String q=talk.post(id,action("ask",""),reader).get("id");
        String answer=talk.post(id,action("ANSWER",q),owner).get("id");
        talk.post(id,action("adopt",answer),owner);
        mvc.perform(get("/mine").with(user("reader"))).andExpect(status().isOk())
            .andExpect(content().string(org.hamcrest.Matchers.containsString("あなたの質問に回答が届きました")));
        mvc.perform(get("/u/author")).andExpect(status().isOk())
            .andExpect(content().string(org.hamcrest.Matchers.containsString("動作確認")));
        library.save(id,"author",form("PRIVATE",1));
        mvc.perform(get("/mine").with(user("reader"))).andExpect(status().isOk())
            .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("動作確認"))));
        mvc.perform(get("/u/author")).andExpect(status().isOk())
            .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("動作確認"))));
    }

    @Test void blockedCannotReply() {
        String id=create("PUBLIC");
        String q=talk.post(id,action("ask",""),reader).get("id");
        community.relation("reader","author","block");
        assertThrows(ResponseStatusException.class,()->talk.post(id,action("REPLY",q),owner));
    }

    @Test void answererCanSplitAndSeeSource() {
        String id=create("PUBLIC");
        String q=talk.post(id,action("ask",""),reader).get("id");
        String reply=talk.post(id,action("REPLY",q),reader).get("id");
        talk.post(id,action("direct",reply),owner);
        assertEquals(1,reminders.waiting("author").size());
        String answer=talk.threads(id,1,"author").getFirst().messages().getFirst().id();
        String fork=talk.post(id,action("split",answer),owner).get("id");
        var threads=talk.threads(id,1,"author");
        assertEquals(2,threads.size());
        var independent=threads.stream().filter(t->t.question().id().equals(fork)).findFirst().orElseThrow();
        assertEquals(q,independent.question().sourceQuestion());
        assertEquals(q,reminders.waiting("author").getFirst().id());
        assertEquals(1,reminders.waiting("author").size());
        assertEquals(answer,independent.messages().getFirst().id());
        assertEquals("reader",independent.question().author());
    }

    @Test void cannotSplitOtherAnswer() {
        String id=create("PUBLIC");
        String q=talk.post(id,action("ask",""),reader).get("id");
        String reply=talk.post(id,action("REPLY",q),reader).get("id");
        talk.post(id,action("direct",reply),owner);
        String answer=talk.threads(id,1,"author").getFirst().messages().getFirst().id();
        assertThrows(ResponseStatusException.class,()->talk.post(id,action("split",answer),reader));
    }

    @Test void personalHideOnlyForReader() throws Exception {
        String id=create("PUBLIC");
        String q=talk.post(id,action("ask",""),reader).get("id");
        String reply=talk.post(id,new Post("REPLY",q,"非表示専用",1,1,4,6),owner).get("id");
        talk.post(id,action("hide",reply),reader);
        library.save(id,"author",form("PUBLIC",1));
        talk.post(id,new Post("transfer",q,"",2,1,0,2),owner);
        assertTrue(talk.threads(id,2,"reader").getFirst().messages().isEmpty());
        assertTrue(library.search("非表示専用","","","reader").isEmpty());
        assertEquals(1,library.search("非表示専用","","","other").size());
        mvc.perform(get("/mine").with(user("reader"))).andExpect(status().isOk());
        assertTrue(talk.threads(id,1,"reader").getFirst().messages().isEmpty());
        assertEquals(1,talk.threads(id,1,"other").getFirst().messages().size());
    }

    @Autowired Moderation moderation;
    @Test void moderationFlow() throws Exception {
        String id=create("PUBLIC");
        String q=talk.post(id,action("ask",""),reader).get("id");
        moderation.flag(id,new Flag(q,"","宣伝","report","",""),owner);
        assertEquals(1,talk.threads(id,1,"").size());
        moderation.flag(id,new Flag(q,"","宣伝","pause","",""),owner);
        assertTrue(talk.threads(id,1,"").isEmpty());
        mvc.perform(get("/admin").with(user("author"))).andExpect(status().isForbidden());
        mvc.perform(get("/admin").with(user("operator").roles("ADMIN"))).andExpect(status().isOk());
        mvc.perform(post("/admin").with(user("operator").roles("ADMIN")).with(csrf())
            .param("reason","確認済み").param("action","restore").param("target",q)).andExpect(status().is3xxRedirection());
        assertEquals(1,talk.threads(id,1,"").size());
    }

    @Test void rateLimit() {
        String id=create("PUBLIC");
        for(int i=0;i<12;i++)talk.post(id,action("ask",""),reader);
        var problem=assertThrows(ResponseStatusException.class,()->talk.post(id,action("ask",""),reader));
        assertEquals(429,problem.getStatusCode().value());
    }

    @Autowired Sharing sharing;

    @Test void rotateLinkAfterChangingScope() throws Exception {
        String id=create("LINK");
        String token=sharing.token(id);
        var session=new org.springframework.mock.web.MockHttpSession();
        mvc.perform(get("/s/"+token).session(session)).andExpect(status().is3xxRedirection());
        library.save(id,"author",form("PRIVATE",1));
        library.save(id,"author",form("LINK",2));
        assertNotEquals(token,sharing.token(id));
        mvc.perform(get("/s/"+token)).andExpect(status().isNotFound());
        mvc.perform(get("/g/"+id).session(session)).andExpect(status().isNotFound());
    }

    @Test void staleTabCannotOverwriteDraft() throws Exception {
        mvc.perform(post("/draft/new").contentType("application/json").content("{}")
            .with(user("author")).with(csrf())).andExpect(status().isOk());
        mvc.perform(post("/draft/new").contentType("application/json").content("{}")
            .with(user("author")).with(csrf())).andExpect(status().isConflict());
    }

    @Autowired Reminders reminders;

    @Test void compareUniqueHeadingsOnly() throws Exception {
        var a=new Metric(1,"準備",20,11,0,0);
        var b=new Metric(2,"準備",25,21,0,0);
        var other=new Metric(1,"確認",0,0,0,0);
        var m=new org.springframework.ui.ExtendedModelMap();
        Activity.compare(m,List.of(other,b),List.of(a));
        assertEquals(java.util.Map.of("準備",a),m.get("prior"));
        assertEquals("+29ポイント",b.change(a));
        assertEquals("",other.change(a));
        Activity.compare(m,List.of(a,b),List.of(a));
        assertEquals(java.util.Map.of(),m.get("prior"));
        mvc.perform(get("/example/impact")).andExpect(status().isNotFound());
    }

    @Test void limitsRegistrationSeparately() throws Exception {
        for(int n=1;n<=6;n++) {
            mvc.perform(post("/register").with(csrf()).param("username","x").param("password","x")
                .with(req->{req.setRemoteAddr("192.0.2.5");return req;}))
                .andExpect(status().is(n<=5?200:429));
        }
        mvc.perform(post("/register").with(csrf()).param("username","x").param("password","x")
            .with(req->{req.setRemoteAddr("192.0.2.6");return req;})).andExpect(status().isOk());
        var clock=org.mockito.Mockito.mock(java.time.Clock.class);
        var limit=new AccountLimit(clock);
        for(int i=0;i<15;i++)assertTrue(limit.accept("local",false));
        assertFalse(limit.accept("local",false));
        assertTrue(limit.accept("local",true));
        org.mockito.Mockito.when(clock.millis()).thenReturn(60000L);
        assertTrue(limit.accept("local",false));
    }
    @Autowired PushAlerts alerts;
    @org.springframework.test.context.bean.override.mockito.MockitoBean WebPush push;

    @Test void pushIsPrivateAndExpires() throws Exception {
        String endpoint="https://web.push.apple.com/example";
        var device=new PushAlerts.Subscription("author",endpoint);
        org.mockito.Mockito.when(push.publicKey()).thenReturn("test");
        org.mockito.Mockito.when(push.send(endpoint)).thenReturn(410);
        alerts.update(owner,device);
        var now=java.time.LocalDateTime.of(2026,12,23,18,0);
        alerts.deliver(device,now);
        org.mockito.Mockito.verify(push,org.mockito.Mockito.never()).send(endpoint);
        talk.post(create("PUBLIC"),action("ask",""),reader);
        alerts.deliver(device,now);
        alerts.deliver(device,now);
        org.mockito.Mockito.verify(push).send(endpoint);
        assertEquals(false,alerts.key(owner).get("active"));
    }

    @Test void differentMemberCannotChangePushPreference() throws Exception {
        mvc.perform(post("/push").with(user("reader")).with(csrf())
            .contentType("application/json").content("""
                {"name":"author","endpoint":""}
                """)).andExpect(status().isBadRequest());
        mvc.perform(post("/push").with(user("reader"))).andExpect(status().isForbidden());
    }

    @Test void onlyOneDaytimeReminder() throws Exception {
        var morning=java.time.LocalDateTime.of(2026,12,23,9,0);
        String id=create("PUBLIC");
        assertFalse(reminders.claim("author",morning));
        String q=talk.post(id,action("ask",""),reader).get("id");
        talk.post(id,action("REPLY",q),owner);
        mvc.perform(get("/waiting").with(user("author"))).andExpect(redirectedUrl("/g/"+id+"#q-"+q));
        mvc.perform(get("/mine").with(user("author"))).andExpect(status().isOk());
        assertFalse(reminders.claim("reader",morning));
        assertFalse(reminders.claim("author",morning.minusMinutes(1)));
        assertFalse(reminders.claim("author",morning.plusHours(12)));
        assertTrue(reminders.claim("author",morning));
        assertFalse(reminders.claim("author",morning.plusHours(1)));
        assertTrue(reminders.claim("author",morning.plusDays(1)));
        talk.post(id,action("ANSWER",q),owner);
        assertFalse(reminders.claim("author",morning.plusDays(2)));
        mvc.perform(get("/waiting").with(user("author"))).andExpect(redirectedUrl("/mine#waiting"));
    }

    @Test void invalidRange() {
        String id=create("PUBLIC");
        assertThrows(ResponseStatusException.class,()->talk.post(id,new Post("ask","","内容",1,1,-1,20),reader));
    }
}
