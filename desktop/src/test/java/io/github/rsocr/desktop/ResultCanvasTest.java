package io.github.rsocr.desktop;

import io.github.rsocr.desktop.Presentation.Box;
import io.github.rsocr.desktop.Presentation.Panel;
import io.github.rsocr.desktop.Presentation.Run;
import io.github.rsocr.desktop.Presentation.TextBlock;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ResultCanvasTest {
    private static final Box FRAME=new Box(8,112,224,48);
    private static final Box UPPER=new Box(32,120,198,16);
    private static final Box LOWER=new Box(32,136,198,16);

    @Test void shortAndLongDialogueUseTheSamePreferredFont() {
        var brief=ResultCanvas.translationLayout(panel(List.of(),List.of(new TextBlock(UPPER,"你好。")))).getFirst();
        var units=List.of(
                new TextBlock(UPPER,"所有属性在面对其他属性时都有\n效果绝佳或效果不好的情况。"),
                new TextBlock(LOWER,"宝可梦的属性相克关系，\n可能会左右对战的难易度。"));
        var expanded=ResultCanvas.translationLayout(panel(List.of(),units));
        assertEquals(1,expanded.size());
        var dialogue=expanded.getFirst();
        assertEquals(ResultCanvas.DIALOGUE_FONT_SIZE,brief.text().fontSize());
        assertEquals(brief.text().fontSize(),dialogue.text().fontSize());
        assertEquals(brief.box(),dialogue.box());
        assertEquals(3,dialogue.text().lines().size());
        assertEquals("所有属性在面对其他属性时都有效果绝佳或效果不好的情况。宝可梦的属性相克关系，可能会左右对战的难易度。",
                String.join("",dialogue.text().lines()));
    }

    @Test void mixedDialogueKeepsTheJapaneseRowClearAndReflowsWithinItsOwnRow() {
        var raw=new Run(32,120,40,16,"前のことば",false);
        var block=new TextBlock(LOWER,"在这一轮\n试试看吧。");
        var layout=ResultCanvas.translationLayout(panel(List.of(raw),List.of(block))).getFirst();
        assertEquals(LOWER,layout.box());
        assertEquals(List.of("在这一轮试试看吧。"),layout.text().lines());
        assertEquals(ResultCanvas.DIALOGUE_FONT_SIZE,layout.text().fontSize());
    }

    @Test void originalPageBreakStartsTheNextParagraphWithoutAnEmptyRow() {
        String first="它对水和地面属性优势显著。";
        String second="但是，它对火属性的宝可梦居于劣势。";
        for(String separator:List.of("\n\n","\n \t\n")) {
            var block=new TextBlock(new Box(32,120,198,32),first+separator+"但是，它对火属性的\n宝可梦居于劣势。");
            var layout=ResultCanvas.translationLayout(panel(List.of(),List.of(block))).getFirst().text();
            assertEquals(List.of(first,second),layout.lines());
            assertEquals(ResultCanvas.DIALOGUE_FONT_SIZE,layout.fontSize());
        }
    }

    @Test void aVeryLongSentenceUsesTheWholeBoxBeforeReducingItsFont() {
        String text="一段需要保留的完整译文。".repeat(16);
        var placed=ResultCanvas.translationLayout(panel(List.of(),List.of(new TextBlock(UPPER,text)))).getFirst();
        assertTrue(placed.box().height()>UPPER.height());
        assertTrue(placed.text().fontSize()<ResultCanvas.DIALOGUE_FONT_SIZE);
        assertEquals(text,String.join("",placed.text().lines()));
    }

    private static Panel panel(List<Run> runs,List<TextBlock> translations) {
        return new Panel("field_dialog","对白",FRAME,FRAME,0,"","recognized",runs,List.of(),List.of(),translations);
    }
}
