package io.github.rsocr.desktop.translation;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.rsocr.OcrEngine;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class DialogueEvidenceRegressionTest {
    private static TranslationEngine engine;

    @BeforeAll static void loadResource() throws Exception {
        engine=new TranslationEngine(new ObjectMapper());
    }

    private static OcrEngine.Region region(String type,String text,String status) {
        return new OcrEngine.Region(List.of(type),"check",new int[]{8,112,224,48},1,text,status,List.of());
    }

    private static List<TranslationEngine.Result> read(TranslationSession session,String type,String raw,long now) {
        return session.translate(List.of(region(type,raw,"recognized")),null,now).regions().getFirst().units();
    }

    @Test void reviewedTransitionSurvivesBriefGapsAndExpiresWithTheSession() {
        String type="intro_dialog",confirmation="Xvくん だね？",next="‥‥そうか！";
        long now=10_000_000_000L;
        for(String game:List.of("both","ruby","sapphire")) {
            var session=new TranslationSession(engine);
            session.configure(game,"");
            assertNull(read(session,type,next,now).getFirst().chinese());
            read(session,type,confirmation,now+1);
            assertTrue(session.translate(List.of(region(type,"","pending")),null,now+2).regions().getFirst().units().isEmpty());
            assertTrue(session.translate(List.of(),null,now+3).regions().isEmpty());
            assertTrue(read(session,type,"",now+4).isEmpty());
            assertEquals("啊，原来是这样！",read(session,type,next,now+5).getFirst().chinese());
            read(session,type,confirmation,now+6);
            read(session,type,"",now+7);
            assertNull(read(session,type,next,now+3_000_000_000L).getFirst().chinese());
            read(session,type,confirmation,now+4_000_000_000L);
            session.resetLayout();
            assertNull(read(session,type,next,now+4_000_000_001L).getFirst().chinese());
            read(session,type,confirmation,now+5_000_000_000L);
            read(session,type,"おとこのこ？\nそれとも おんなのこ？",now+5_000_000_001L);
            assertNull(read(session,type,next,now+5_000_000_002L).getFirst().chinese());
        }
    }

    @Test void visibleVersionTermNarrowsOnlyTheCurrentDialogue() {
        String type="field_dialog";
        for(var version:List.of(List.of("マグマ","熔岩队"),List.of("アクア","海洋队"))) {
            String team=version.getFirst();
            var session=new TranslationSession(engine);
            var introduction="‥‥そういえば さっき "+team+"だんは\n「カナズミにも ねらっている ものがある」";
            var end="「カナズミにも ねらっている ものがある」\nとか いってたよね‥‥？";
            assertNull(read(session,type,end,0).getFirst().chinese());
            assertNull(read(session,type,introduction,1).getFirst().chinese());
            var translated=read(session,type,end,2).getFirst();
            assertEquals("那个"+version.getLast()+"的小混混\n不是说他们也在找卡那兹市的\n什么东西吗？",translated.chinese());
            assertTrue(translated.citations().stream().anyMatch(c->c.path("qid").asText().contains("gExpandedPlaceholder_")));
            var unrelated=session.translate(List.of(region(type,"きょうは これぐらいに しといてやらぁ！","recognized")),null,3);
            assertEquals("both",unrelated.game());
            assertEquals("今天就先放过你吧！",unrelated.regions().getFirst().units().getFirst().chinese());
            var place=read(session,"summary_memo",team+"だん アジトで であった",4).getFirst();
            assertEquals(version.getLast()+"基地相遇。",place.chinese());
        }
    }

    @Test void battleDefeatUsesTheNativeCallAndOwnPage() {
        var session=new TranslationSession(engine);
        var opening=read(session,"battle_message","ううーん よそう していたより\nキミは ビッグウェーブ！",0).getFirst();
        assertTrue(opening.translated());
        assertTrue(opening.citations().stream().anyMatch(c->c.path("observedUsage").path("symbol").asText().endsWith("BrawlyDefeat")));
        assertFalse(opening.chinese().contains("徽章"));
        var last=read(session,"battle_message","わかった！\nこの バッジを もっていきな！",1).getFirst();
        assertEquals("好的，你让我心服口服了。\n收下这枚道馆徽章吧！",last.chinese());
        var named=read(session,"battle_message","うわぁ！\nやっぱり Xvさんは つよいよ！",2).getFirst();
        assertEquals("哇！\nXv，你果然很强啊！",named.chinese());
        assertTrue(named.citations().stream().anyMatch(c->c.path("observedUsage").path("symbol").asText().equals("VictoryRoad_1F_Text_WallyDefeat")));
        var recovered=read(session,"battle_message","‥‥もう いいよ",3).getFirst();
        assertEquals("这就足够了。",recovered.chinese());
        assertTrue(recovered.citations().stream().allMatch(c->c.hasNonNull("correspondenceId")));
    }

    @Test void abilityTemplatesUseOnlyTypedValuesAndActuallyObservedRows() {
        String type="battle_message";
        var session=new TranslationSession(engine);
        String scroll="あいての ピカチュウの せいでんきで";
        String first="ミズゴロウは\n"+scroll;
        String second=scroll+"\nまひして わざが でにくくなった！";
        assertNull(read(session,type,second,0).getFirst().chinese());
        assertNull(read(session,type,first,1).getFirst().chinese());
        var complete=read(session,type,second,2).getFirst();
        assertEquals("对手皮卡丘的静电\n使水跃鱼麻痹了！\n很难使出招式！",complete.chinese());
        assertTrue(complete.bindings().stream().anyMatch(b->b.sourceSlot().equals("AFFECTED_ACTOR")&&
            b.identitySource().equals("observed_earlier_dialogue_row")));
        read(session,type,first,3);
        assertNull(read(session,type,"あいての ピチューの せいでんきで\nまひして わざが でにくくなった！",4).getFirst().chinese());
        assertNull(read(session,type,"やせいの キノココの キズぐすりで\nミズゴロウは ねむってしまった！",5).getFirst().chinese());
        assertEquals("野生的蘑蘑菇的孢子\n使得水跃鱼中毒了！",
            read(session,type,"やせいの キノココの ほうしで\nミズゴロウは どくをあびた！",6).getFirst().chinese());
        var stat=read(session,type,"あいての キャモメは するどいめで\nめいちゅうりつが さがらない！",7).getFirst();
        assertTrue(stat.sourceQids().stream().anyMatch(qid->qid.endsWith("BattleText_PreventedLoss")));
        var cured=read(session,type,"あいての アーボは だっぴで\nどくじょうたいが なおった！",8).getFirst();
        assertTrue(cured.sourceQids().stream().anyMatch(qid->qid.endsWith("BattleText_CuredProblem")));
    }
}
