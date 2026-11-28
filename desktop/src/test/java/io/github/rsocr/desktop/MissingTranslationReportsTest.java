package io.github.rsocr.desktop;

import java.util.List;
import org.junit.jupiter.api.Test;
import io.github.rsocr.desktop.Presentation.*;
import static org.junit.jupiter.api.Assertions.*;

class MissingTranslationReportsTest {
    private final MissingTranslationReports reports=new MissingTranslationReports();
    private final MissingTranslationReports.Scope scope=new MissingTranslationReports.Scope("ruby",0,"");
    private static final Box CLIP=new Box(0,112,240,48);
    private static Run run(String text) {return new Run(8,120,96,16,text,false);}
    private static Panel panel(String status,List<Run> runs,List<TextBlock> translations) {
        return new Panel("field_dialog","对白",CLIP,CLIP,0,"原文",status,runs,List.of(),List.of(),translations);
    }
    private MissingTranslationReports.Request claim(Panel panel) {return reports.claim(scope,List.of(panel));}

    @Test void reportsJapaneseRunsEvenWhenOtherUnitsAlreadyDisplayChinese() {
        var request=claim(panel("recognized",List.of(run("まだです")),List.of(new TextBlock(CLIP,"已经翻译的部分"))));
        assertNotNull(request);
        assertEquals("まだです",request.panels().getFirst().runs().getFirst().raw());
        assertEquals("field_dialog",request.panels().getFirst().key());
    }

    @Test void supportsKanjiKatakanaAndHalfWidthKatakana() {
        for(String text:List.of("未翻訳","ポケモン","ﾎﾟｹﾓﾝ"))
            assertNotNull(claim(panel("recognized",List.of(run(text)),List.of())),text);
    }

    @Test void ignoresPendingEmptyTranslatedAndNonJapaneseResults() {
        assertNull(claim(panel("pending",List.of(run("待っています")),List.of())));
        assertNull(claim(panel("recognized",List.of(),List.of(new TextBlock(CLIP,"完整中文")))));
        assertNull(claim(panel("recognized",List.of(run("123 HP Lv. / ! �")),List.of())));
        assertNull(reports.claim(scope,List.of()));
    }

    @Test void ignoresClippedOutText() {
        for(var run:List.of(new Run(240,120,8,16,"あ",false),new Run(8,160,8,16,"あ",false),
                new Run(8,120,0,16,"あ",false),new Run(-8,120,8,16,"あ",false)))
            assertNull(claim(panel("recognized",List.of(run),List.of())));
        assertNotNull(claim(panel("recognized",List.of(new Run(-4,120,8,16,"あ",false)),List.of())));
    }

    @Test void repeatedFramesCursorChangesAndOtherPanelsDoNotDuplicateCases() {
        var original=panel("recognized",List.of(run("まだです")),List.of());
        assertNotNull(claim(original));
        assertNull(claim(original));
        assertNull(claim(new Panel(original.key(),original.name(),CLIP,CLIP,0,original.raw(),original.status(),
                original.runs(),List.of(new Pointer(0,120)),List.of(),List.of())));
        assertNull(reports.claim(scope,List.of()));
        assertNull(claim(original));
        var other=new Panel("battle_message","对战",CLIP,CLIP,1,"次", "recognized",List.of(run("次です")),List.of());
        var request=reports.claim(scope,List.of(original,other));
        assertEquals(List.of("battle_message"),request.panels().stream().map(MissingTranslationReports.MissingPanel::key).toList());
    }

    @Test void newMissingTextAndChangedSettingsCanProduceTheirOwnReports() {
        var panel=panel("recognized",List.of(run("まだです")),List.of());
        assertNotNull(claim(panel));
        assertNotNull(claim(panel("recognized",List.of(run("次です")),List.of())));
        assertNotNull(reports.claim(new MissingTranslationReports.Scope("sapphire",0,""),List.of(panel)));
        assertNotNull(reports.claim(new MissingTranslationReports.Scope("ruby",1,""),List.of(panel)));
        assertNotNull(reports.claim(new MissingTranslationReports.Scope("ruby",0,"サトシ"),List.of(panel)));
    }

    @Test void failedSaveCanRetryWithoutReleasingOtherQueuedCases() {
        var first=panel("recognized",List.of(run("まだです")),List.of());
        var second=panel("recognized",List.of(run("次です")),List.of());
        var request=claim(first);assertNotNull(claim(second));
        reports.failed(request);
        assertNotNull(claim(first));assertNull(claim(second));
    }
}
