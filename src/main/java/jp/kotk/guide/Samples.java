package jp.kotk.guide;

import java.util.List;
import org.springframework.boot.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@ConditionalOnProperty(name="guide.samples",havingValue="true")
class Samples implements ApplicationRunner {
    private final Library library;
    private final org.springframework.jdbc.core.simple.JdbcClient db;
    Samples(Library library, org.springframework.jdbc.core.simple.JdbcClient db) {
        this.library = library;
        this.db = db;
    }

    @Transactional
    public void run(ApplicationArguments args) {
        if (db.sql("select count(*) from members where username<>'!operator'").query(Integer.class).single()>0) return;
        db.sql("insert into members values('しおり編集室','disabled')").update();
        sample("暮らし","お気に入りの本を包む","紙を切らずに、文庫本にぴったりのカバーを折ります。",
            new Step(1,"紙の高さを合わせる","紙の中央に本を置き、上下を本の高さに合わせて折ります。",0),
            new Step(2,"表紙を差し込む","左右の余りを内側に折り、表紙と裏表紙をそれぞれの折り返しに差し込みます。",0));
        sample("IT・学習","Javaの課題を提出する","ファイル名の確認から、提出後に見ておきたいポイントまで。",
            new Step(1,"ファイルを保存する","エディターで Main.java を保存します。",0),
            new Step(2,"提出ファイルを選ぶ","提出前にファイルを選び、名前と容量を確認します。合格したら学校の提出フォームに添付します。",0,"""
                [{"type":"check","title":"提出前の確認","rows":[
                  {"kind":"file","label":"Main.java","required":true,"min":"","max":"","prefix":"","format":"any",
                   "ext":"java","name":"Main.java","mb":"2","hint":"Main.java.txt のように拡張子が重なっていないか確認しましょう。"}
                ]}]
                """),
            new Step(3,"提出を確認する","提出済みの表示とファイル名を確認します。",0));
        String id=sample("料理","玉ねぎたっぷりのカレー","甘みを引き出す炒め方と、火を止める目安を覚えよう。",
            new Step(1,"材料をそろえる","2人分の玉ねぎ1個を薄切りにし、にんじん半分とじゃがいも1個は小さめの一口大に切ります。",0,"""
                [{"type":"scale","title":"人数に合わせて野菜を用意","details":true,"base":"2","rows":[
                  {"label":"玉ねぎ","amount":"1","unit":"個"},
                  {"label":"にんじん","amount":"0.5","unit":"本"},
                  {"label":"じゃがいも","amount":"1","unit":"個"}
                ]}]
                """),
            new Step(2,"玉ねぎを炒める","鍋に油をひき、玉ねぎを中火でしんなりするまで炒めます。",300,"""
                [{"type":"branch","title":"玉ねぎの様子は？","rows":[
                  {"label":"まだ白くてかたい","help":"焦げないように混ぜながらもう少し炒め、透き通ってきたら再確認します。"},
                  {"label":"透き通ってやわらかい","help":"しんなりした目安です。残りの野菜を加えましょう。"}
                ]}]
                """),
            new Step(3,"野菜を煮込む","残りの野菜を入れ、ルウの箱に書かれた分量の水を加えます。野菜がやわらかくなるまで煮ます。",900),
            new Step(4,"ルウを溶かす","火を止めてルウを溶かし、弱火で混ぜながらとろみをつけます。",0));
        String q=Library.id();
        int start=library.steps(id,1).get(1).body().indexOf("しんなり");
        db.sql("insert into members values('読者サンプル','disabled')").update();
        db.sql("insert into questions values(?,?,1,2,?,?,'しんなり','読者サンプル','どのくらいで火を止めますか？',current_timestamp)")
            .params(q,id,start,start+4).update();
        db.sql("insert into messages values(?,?,'しおり編集室','一切れ持ち上げて、くたっと曲がる頃です。','ANSWER',true,true,current_timestamp)")
            .params(Library.id(),q).update();
    }

    private String sample(String topic,String title,String summary,Step... steps) {
        return library.save("new","しおり編集室",new Form(title,topic,summary,"PUBLIC","",0,List.of(steps)));
    }
}
