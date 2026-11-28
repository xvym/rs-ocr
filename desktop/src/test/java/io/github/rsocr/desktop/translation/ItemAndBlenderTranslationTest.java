package io.github.rsocr.desktop.translation;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.rsocr.Normalizer;
import io.github.rsocr.OcrEngine;
import io.github.rsocr.desktop.Presentation;
import io.github.rsocr.desktop.capture.LiveLayout;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.*;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ItemAndBlenderTranslationTest {
    private static final ObjectMapper JSON=new ObjectMapper();
    private static TranslationEngine engine;

    @BeforeAll static void load() throws Exception {
        engine=new TranslationEngine(JSON);
    }

    private static TranslationEngine.Result lookup(String type,String raw,String game) {
        return engine.lookup(VisibleUnits.split(raw,List.of(type)).getFirst(),type,game);
    }

    @Test void acquisitionUsesCompleteVisibleItemsAndAuditedPockets() {
        var samples=List.of(
            List.of("キズぐすり","伤药","どうぐ","道具"),
            List.of("モンスターボール","精灵球","ボール","精灵球"),
            List.of("オレンのみ","橙橙果","きのみ","树果"),
            List.of("ダウジングマシン","探宝器","たいせつなもの","重要物品"),
            List.of("わざマシン４５","招式学习器45","わざマシン","招式学习器"));
        for(String game:List.of("both","ruby","sapphire"))for(var sample:samples) {
            String item=sample.get(0),pocket=sample.get(2),name=sample.get(1);
            var acquired=lookup("field_dialog",item+"を てにいれた！",game);
            assertEquals("获得了"+name+"。",acquired.chinese());
            assertTrue(acquired.citations().stream().allMatch(c->c.path("sourceLine").asInt()==2446));
            var stored=lookup("field_dialog","ABCは "+item+"を\n"+pocket+"ポケットに しまった！",game);
            assertEquals("ABC将"+name+"\n放在了"+sample.get(3)+"口袋中。",stored.chinese());
            assertTrue(stored.citations().stream().allMatch(c->c.path("sourceLine").asInt()==2448));
            for(var binding:stored.bindings()) {
                assertEquals(binding.raw(),stored.unit().raw().substring(binding.start(),binding.end()));
                if(!binding.sourceSlot().equals("PLAYER"))assertFalse(binding.citations().isEmpty());
            }
        }
    }

    @Test void unknownValuesAndPartialItemPromptsStayInJapanese() {
        assertEquals("item_name_not_in_lexicon",lookup("field_dialog","わざマシン99を てにいれた！","both").reason());
        assertEquals("item_pocket_not_in_lexicon",lookup("field_dialog",
                "ハルカは キズぐすりを\nふめいポケットに しまった！","both").reason());
        for(String text:List.of("わざマシンを てにいれた！","キズぐすりを てにいれた",
                "ハルカは キズぐすりを どうぐポケットに しまった！","ハルカは キズぐすりを どうぐ\nポケットに しまった！"))
            assertNull(lookup("field_dialog",text,"both").chinese(),text);
        assertNull(lookup("battle_message","キズぐすりを てにいれた！","both").chinese());
    }

    private static BufferedImage screenshot(String file,String preset) throws Exception {
        var original=ImageIO.read(Path.of("..",file).toFile());
        return Normalizer.normalize(original,Normalizer.preset(preset,original));
    }

    @Test void blenderPromptAndChoicesUseSeparateVisibleWindowsAndFollowTheCursor() throws Exception {
        var ocr=new OcrEngine(JSON);var live=new LiveLayout(JSON);
        var display=new Presentation(JSON);var translation=new TranslationPresentation();
        var image=screenshot("gba_testcase/Screenshot 2026-10-31 16-07-50.png","gba-5x");
        var session=new TranslationSession(engine);
        for(int selectedRow:List.of(72,88)) {
            if(selectedRow==88) {
                int[] cursor=image.getRGB(192,72,8,16,null,0,8),empty=image.getRGB(192,88,8,16,null,0,8);
                image.setRGB(192,72,8,16,empty,0,8);
                image.setRGB(192,88,8,16,cursor,0,8);
            }
            var located=live.locate(image);
            var regions=ocr.recognize(live.textImage(image,located));
            assertEquals(List.of("blender_message","blender_choice"),regions.stream().map(r->r.typeCandidates().getFirst()).toList());
            var frame=session.translate(regions,image);
            var panels=translation.apply(display.panels(regions,image),frame);
            assertEquals(List.of("你想要再混合树果吗？"),panels.getFirst().translations().stream().map(Presentation.TextBlock::text).toList());
            assertEquals(List.of("是","否"),panels.getLast().translations().stream().map(Presentation.TextBlock::text).toList());
            assertEquals(List.of(new Presentation.Pointer(192,selectedRow)),panels.getLast().pointers());
        }
        var closed=screenshot("gba_testcase/Screenshot 2026-10-31 16-07-48.png","gba-5x");
        assertFalse(live.locate(closed).stream().anyMatch(r->r.typeCandidates().contains("blender_choice")));
        var closedFrame=session.translate(ocr.recognize(closed),closed);
        assertFalse(translation.apply(display.panels(ocr.recognize(closed),closed),closedFrame).stream().anyMatch(p->p.key().equals("blender_choice")));
    }

    @Test void blenderStartupPagesSelectOnlyTheirOwnOriginalText() {
        for(String game:List.of("both","ruby","sapphire")) {
            var session=new TranslationSession(engine);session.configure(game,"");
            for(var sample:List.of(
                    List.of("きのみブレンダーを きどうします","启动了树果混合机。"),
                    List.of("バッグから きのみブレンダーに いれる\nきのみを えらんでください","请从你的包包中选择树果\n放入树果混合机中。"))) {
                String raw=sample.getFirst();
                var r=new OcrEngine.Region(List.of("blender_message"),"standard_1",new int[]{0,112,240,48},1,raw,"recognized",List.of());
                assertEquals(sample.get(1),session.translate(List.of(r)).regions().getFirst().units().getFirst().chinese());
            }
        }
    }

    @Test void blockPromptsKeepTheCurrentlyVisibleColorAndValues() {
        for(String game:List.of("both","ruby","sapphire")) {
            assertEquals("粉色方块做好了！\n级别为12，细腻度是20",
                lookup("blender_message","ももいろポロック ができた！\nレベル12で なめらかさは20だ",game).chinese());
            assertEquals("巨沼怪吃掉了\n红色方块。",lookup("blender_message","ラグラージは あかいポロックを\nたべた！",game).chinese());
            assertEquals("要丢掉\n粉色方块吗？",lookup("field_dialog","ももいろポロックを\nすてても よろしいですか？",game).chinese());
            assertNull(lookup("blender_message","ももいろポロック ができた！\nレベル12で なめらかさは",game).chinese());
            assertNull(lookup("blender_message","キズぐすり ができた！\nレベル12で なめらかさは20だ",game).chinese());
            assertNull(lookup("condition_title","かっこよさ",game).chinese());
        }
    }
}
