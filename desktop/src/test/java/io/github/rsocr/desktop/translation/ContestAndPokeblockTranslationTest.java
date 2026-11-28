package io.github.rsocr.desktop.translation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.rsocr.Normalizer;
import io.github.rsocr.OcrEngine;
import io.github.rsocr.desktop.DesktopApplication;
import io.github.rsocr.desktop.Presentation;
import io.github.rsocr.desktop.capture.LiveLayout;
import java.nio.file.Path;
import java.util.*;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ContestAndPokeblockTranslationTest {
    private static final ObjectMapper JSON=new ObjectMapper();
    private static final Set<String> TYPES=Set.of("summary_contest_moves","summary_contest_description","summary_contest_effect",
            "block_title","block_list","block_flavors");
    private static TranslationEngine engine;

    @BeforeAll static void load() throws Exception {
        engine=new TranslationEngine(JSON);
    }

    private static List<TranslationEngine.Result> lookup(String type,String raw,String game) {
        return VisibleUnits.split(raw,List.of(type)).stream().map(unit->engine.lookup(unit,type,game)).toList();
    }

    @Test void everyOriginalContestEffectAndPokeblockColorIsAvailableForBothGames() throws Exception {
        JsonNode data;
        try(var input=getClass().getResourceAsStream("/translation/runtime.json")) {data=JSON.readTree(input);}
        var seen=new HashMap<String,Integer>();
        for(var row:data.path("desktopRecords")) {
            String type=row.path("types").get(0).asText(),game=row.path("game").asText();
            if(!TYPES.contains(type))continue;
            String text=row.path("matchText").asText(),kind=row.path("kind").asText();
            var unit=new VisibleUnits.Unit(text,0,text.length(),text,kind,List.of());
            var match=engine.lookup(unit,type,game);
            assertEquals(row.path("outputText").asText(),match.chinese(),row.path("qid").asText());
            assertTrue(match.sourceQids().contains(row.path("qid").asText()));
            for(var citation:match.citations())if(citation.has("span")) {
                var span=citation.path("span");
                assertEquals(match.chinese(),citation.path("chinese").asText().substring(span.get(0).asInt(),span.get(1).asInt()));
            }
            seen.merge(game+":"+kind,1,Integer::sum);
        }
        for(String game:List.of("ruby","sapphire")) {
            assertEquals(48,seen.get(game+":contest_description"));
            assertEquals(15,seen.get(game+":pokeblock_list"));
        }
    }

    @Test void numbersAndUnknownFieldsStayVisibleAndLookupsUseTheirOwnPage() {
        var moves=lookup("summary_contest_moves","おぼえているわざ\nかっこよさ 10まんボルト ＰＰ０／１５\nたくましさ かみつ� PP25/25\nもどる","both");
        assertEquals(List.of("已学会的招式","帅气","十万伏特 ＰＰ０／１５","强壮","かみつ� PP25/25","退出"),moves.stream().map(TranslationEngine.Result::output).toList());
        assertNull(moves.get(4).chinese());
        var blocks=lookup("block_list","あかいポロック Lv11\nももいろポロック　Lv ９９\nケースをしまう","both");
        assertEquals(List.of("红色方块 Lv11","粉色方块　Lv ９９","收起盒子"),blocks.stream().map(TranslationEngine.Result::output).toList());
        var flavors=lookup("block_flavors","からい にがい\nしぶい すっぱい\nあまい なめらかさ21","both");
        assertEquals(List.of("辣味","苦味","涩味","酸味","甜味","细腻度21"),flavors.stream().map(TranslationEngine.Result::output).toList());
        assertEquals(List.of("效果","表演 ６","妨碍"),lookup("summary_contest_effect","こうか\nアピール ６\nぼうがい","both").stream().map(TranslationEngine.Result::output).toList());
        var fragment=lookup("summary_contest_description","せつめい\nおなじ タイプの アピールを した","both");
        assertTrue(fragment.getFirst().translated());assertNull(fragment.getLast().chinese());
        assertNull(lookup("block_title","キズぐすり","both").getFirst().chinese());
        assertNull(lookup("block_flavors","かっこよさ","both").getFirst().chinese());
        assertNull(lookup("condition_title","かっこよさ","both").getFirst().chinese());
    }

    @Test void frozenScreenshotsTranslateAllVisiblePageFieldsAndAllocateTheirBlocks() throws Exception {
        var reference=JSON.readTree(Path.of("../corpus/visible-windows/reference.json").toFile());
        var ocr=new OcrEngine(JSON);var layout=new LiveLayout(JSON);var presentation=new Presentation(JSON);
        var groups=new LinkedHashMap<String,List<JsonNode>>();
        for(var fixture:reference.path("regions"))if(TYPES.contains(fixture.path("typeCandidates").get(0).asText()))
            groups.computeIfAbsent(fixture.path("source").asText(),ignored->new ArrayList<>()).add(fixture);
        int count=0;
        for(var entry:groups.entrySet()) {
            var original=ImageIO.read(Path.of("..",entry.getKey()).toFile());
            String preset=DesktopApplication.autoProfile(original.getWidth(),original.getHeight());
            double gain=preset.equals("ngc-capture")?.82:.984;
            var image=Normalizer.normalize(original,Normalizer.preset(preset,original));
            var regions=ocr.recognize(layout.textImage(image,layout.locate(image,gain),gain),gain);
            var session=new TranslationSession(engine);
            var frame=session.translate(regions,image);
            var drawn=new TranslationPresentation().apply(presentation.panels(regions,image),frame);
            for(var fixture:entry.getValue()) {
                String type=fixture.path("typeCandidates").get(0).asText(),id=fixture.path("id").asText();
                var region=frame.regions().stream().filter(r->r.key().equals(type)).findFirst().orElseThrow();
                assertEquals(fixture.path("japanese").asText(),region.raw(),id);
                assertFalse(region.units().isEmpty(),id);
                assertTrue(region.units().stream().allMatch(TranslationEngine.Result::translated),id+" "+region.units().stream().filter(u->!u.translated()).map(u->u.unit().raw()).toList());
                var panel=drawn.stream().filter(p->p.key().equals(type)).findFirst().orElseThrow();
                assertEquals(region.units().size(),panel.translations().size(),id);
                assertEquals(region.raw(),panel.raw(),id);
                count++;
            }
        }
        assertEquals(35,count);
    }

    @Test void nativeMoveListCaptionUsesTheSameSourceInBothLayouts() throws Exception {
        var reference=JSON.readTree(Path.of("../corpus/visible-windows/reference.json").toFile());
        var ocr=new OcrEngine(JSON);
        var layout=new LiveLayout(JSON);
        var presentation=new Presentation(JSON);
        var rendered=new TranslationPresentation();
        var types=Set.of("summary_battle_moves","summary_contest_moves");
        var checked=new HashSet<String>();
        for(var fixture:reference.path("regions")) {
            String type=fixture.path("typeCandidates").get(0).asText();
            if(!types.contains(type)||!fixture.path("japanese").asText().startsWith("おぼえているわざ\n"))continue;
            var original=ImageIO.read(Path.of("..",fixture.path("source").asText()).toFile());
            String profile=DesktopApplication.autoProfile(original.getWidth(),original.getHeight());
            double gain=profile.equals("ngc-capture")?.82:.984;
            var image=Normalizer.normalize(original,Normalizer.preset(profile,original));
            var regions=ocr.recognize(layout.textImage(image,layout.locate(image,gain),gain),gain);
            var frame=new TranslationSession(engine).translate(regions,image);
            var label=frame.regions().stream().filter(r->r.key().equals(type)).findFirst().orElseThrow().units().getFirst();
            assertEquals("learned_moves_label",label.unit().kind());
            assertEquals("已学会的招式",label.chinese());
            assertEquals(List.of("rs.common.move_descriptions.MoveDescription_Assist"),label.sourceQids());
            var panel=rendered.apply(presentation.panels(regions,image),frame).stream().filter(p->p.key().equals(type)).findFirst().orElseThrow();
            assertTrue(panel.translations().stream().anyMatch(block->block.text().equals(label.chinese())));
            checked.add(type);
        }
        assertEquals(types,checked);
    }
}
