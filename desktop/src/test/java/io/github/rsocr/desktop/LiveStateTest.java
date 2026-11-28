package io.github.rsocr.desktop;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.rsocr.*;
import io.github.rsocr.desktop.capture.*;
import io.github.rsocr.desktop.translation.TranslationEngine;
import io.github.rsocr.desktop.translation.TranslationPresentation;
import io.github.rsocr.desktop.translation.TranslationSession;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class LiveStateTest {
    private final AtomicLong clock=new AtomicLong();
    private LiveState state() {return new LiveState(layout,clock::get);}
    private LiveState.Job stableJob(LiveState state) {clock.addAndGet(LiveState.STABILITY_NANOS);return state.job();}
    private final ObjectMapper json=new ObjectMapper();
    private final LiveLayout layout=new LiveLayout(json);
    private final OcrEngine engine=new OcrEngine(json);
    LiveStateTest() throws Exception {}
    private BufferedImage image(String source) throws Exception {
        var im=ImageIO.read(Path.of("..",source).toFile());return Normalizer.normalize(im,Normalizer.preset(DesktopApplication.autoProfile(im.getWidth(),im.getHeight()),im));
    }
    private BufferedImage dialogue() throws Exception {return image("gba_testcase/Screenshot 2026-10-31 15-38-28.png");}
    private BufferedImage copy(BufferedImage im) {var out=new BufferedImage(240,160,BufferedImage.TYPE_INT_RGB);out.setRGB(0,0,240,160,im.getRGB(0,0,240,160,null,0,240),0,240);return out;}
    private BufferedImage paletteFade(BufferedImage original,double gain,int step) {
        var faded=copy(original);
        for(int y=0;y<160;y++)for(int x=0;x<240;x++) {
            int source=original.getRGB(x,y),rgb=0;
            for(int shift:new int[]{16,8,0}) {
                int value=Math.max(0,(int)Math.round(((source>>shift)&255)*31/(255*.984))-step);
                rgb=(rgb<<8)|(int)Math.round(((value<<3)|(value>>2))*gain);
            }
            faded.setRGB(x,y,rgb);
        }
        return faded;
    }

    @Test void tallFieldPartyMenusKeepEveryRowThroughTranslation() throws Exception {
        var fiveRows=image("gba_testcase/Screenshot 2026-10-31 15-44-20.png");
        var presentation=new Presentation(json);
        var translation=new TranslationSession(new TranslationEngine(json));
        var renderer=new TranslationPresentation();
        for(int count=6;count<=8;count++) {
            int top=160-16*(count+1);
            var frame=copy(fiveRows);
            frame.setRGB(160,top,80,8,fiveRows.getRGB(160,64,80,8,null,0,80),0,80);
            // Extend the original window with an unselected copy of its field-move row.
            for(int y=top+8;y<72;y+=16) {
                frame.setRGB(160,y,80,16,fiveRows.getRGB(160,88,80,16,null,0,80),0,80);
                frame.setRGB(176,y,56,16,fiveRows.getRGB(176,72,56,16,null,0,56),0,56);
            }
            var located=layout.locate(frame,.984);
            var menu=located.stream().filter(r->r.typeCandidates().equals(List.of("party_field_action"))).findFirst().orElseThrow();
            assertArrayEquals(new int[]{160,top,80,160-top},menu.logicalBox());
            assertTrue(located.stream().anyMatch(r->r.typeCandidates().equals(List.of("party_short_prompt"))));
            var raw=engine.recognize(layout.textImage(frame,located,.984),.984);
            var recognized=raw.stream().filter(r->r.typeCandidates().equals(menu.typeCandidates())).findFirst().orElseThrow();
            assertEquals(menu.variant(),recognized.variant());
            assertArrayEquals(menu.logicalBox(),recognized.logicalBox());
            assertEquals("そらをとぶ\n".repeat(count-4)+"つよさをみる\nならびかえ\nもちもの\nやめる",recognized.rawOcr());
            var panels=renderer.apply(presentation.panels(raw,frame),translation.translate(raw,frame));
            var panel=panels.stream().filter(p->p.key().equals("party_field_action")).findFirst().orElseThrow();
            assertEquals(new Presentation.Box(160,top,80,160-top),panel.frame());
            assertEquals(count,panel.translations().size());
            for(int row=0;row<count;row++)assertEquals(top+8+16*row,panel.translations().get(row).box().y());
        }
    }

    @Test void allBattleActionCursorPositionsKeepTheSameText() throws Exception {
        var saved=Path.of("../bugreport/case-20261119-094658-957-9791168147045576318/normalized.png");
        org.junit.jupiter.api.Assumptions.assumeTrue(Files.isRegularFile(saved));
        var original=ImageIO.read(saved.toFile());
        var plain=copy(original);
        int background=plain.getRGB(192,120);
        for(int y=120;y<136;y++)for(int x=192;x<200;x++)plain.setRGB(x,y,background);
        var presentation=new Presentation(json);
        for(int x:List.of(144,192))for(int y:List.of(120,136)) {
            var arrow=copy(plain);
            arrow.setRGB(x,y,8,16,original.getRGB(192,120,8,16,null,0,8),0,8);
            var located=layout.locate(arrow,.984);
            var raw=engine.recognize(layout.textImage(arrow,located,.984));
            var menu=raw.stream().filter(r->r.typeCandidates().equals(List.of("battle_action"))).findFirst().orElseThrow();
            assertEquals("たたかう バッグ\nポケモン にげる",menu.rawOcr());
            var panel=presentation.panels(raw,arrow).stream().filter(p->p.key().equals("battle_action")).findFirst().orElseThrow();
            assertEquals(List.of(new Presentation.Pointer(x,y)),panel.pointers());
            var live=state();live.newSession(1);live.observe(plain,.984,0);
            var job=stableJob(live);assertNotNull(job);
            live.complete(job,engine.recognize(job.image(),job.gain()));
            live.observe(arrow,.984,0);
            assertNull(live.job(),"Cursor moves must not restart text OCR");
        }
    }

    @Test void visiblePaletteFadesKeepBothDialogueLayoutsAndCurrentGlyphs() throws Exception {
        var battle=image("gba_testcase/Screenshot 2026-10-31 15-46-00.png");
        for(var source:List.of(battle,dialogue())) {
            var expected=engine.recognize(source).stream()
                .filter(r->Set.of("battle_message","field_dialog").contains(r.typeCandidates().getFirst())).findFirst().orElseThrow();
            assertFalse(expected.rawOcr().isBlank());
            for(double gain:new double[]{.984,.82})for(int step:new int[]{3,8,12,15}) {
                var faded=paletteFade(source,gain,step);
                var state=state();state.newSession(1);state.observe(faded,gain,0);
                var job=stableJob(state);assertNotNull(job,"gain="+gain+" fade="+step);
                assertTrue(state.complete(job,engine.recognize(job.image(),job.gain())));
                var actual=state.snapshot().regions().stream().filter(r->r.typeCandidates().equals(expected.typeCandidates())).findFirst().orElseThrow();
                assertEquals(expected.rawOcr(),actual.rawOcr(),"gain="+gain+" fade="+step);
            }
            var black=paletteFade(source,.984,31);
            assertTrue(layout.locate(black,.984).isEmpty());
            assertTrue(engine.recognize(black,.984).isEmpty());
            var damaged=paletteFade(source,.984,12);
            for(int y=112;y<120;y++)for(int x=0;x<240;x++)damaged.setRGB(x,y,0);
            assertTrue(layout.locate(damaged,.984).stream().noneMatch(r->r.typeCandidates().equals(expected.typeCandidates())));
        }
    }
    @Test void geometryMatchesTheFrozenDetectorOnAll456ExistingImages() throws Exception {
        var ref=json.readTree(Path.of("../reports/s3-acceptance/reference.json").toFile());int panels=0;
        var blenderChoices=new HashSet<String>();
        var dialogueChoices=new HashSet<String>();
        var battleChoices=new HashSet<String>();
        var blockChoices=new HashSet<String>();
        var conditionChoices=new HashSet<String>();
        for(var entry:ref.get("images")) {
            var im=image(entry.get("source").asText());double gain=entry.get("id").asText().startsWith("NGC")?.82:.984;
            var expected=engine.recognize(im,gain);var actual=layout.locate(im,gain);
            var cursorSeparated=engine.recognize(layout.textImage(im,actual,gain),gain);
            assertEquals(expected.stream().map(r->r.typeCandidates()+":"+r.rawOcr()).toList(),cursorSeparated.stream().map(r->r.typeCandidates()+":"+r.rawOcr()).toList(),"Frozen screenshot results must stay unchanged: "+entry.get("id").asText());
            assertEquals(expected.size(),actual.size(),entry.get("id").asText());
            for(int i=0;i<expected.size();i++) {
                assertEquals(expected.get(i).typeCandidates(),actual.get(i).typeCandidates());assertEquals(expected.get(i).variant(),actual.get(i).variant());
                assertArrayEquals(expected.get(i).logicalBox(),actual.get(i).logicalBox());assertEquals("pending",actual.get(i).status());
                assertTrue(actual.get(i).characters().isEmpty());assertEquals("",actual.get(i).rawOcr());
            }
            for(var region:cursorSeparated) {
                switch(region.typeCandidates().getFirst()) {
                    case "blender_choice" -> blenderChoices.add(entry.get("id").asText());
                    case "field_dialog_choice" -> {
                        assertEquals("はい\nいいえ",region.rawOcr());
                        assertArrayEquals(new int[]{160,64,56,48},region.logicalBox());
                        dialogueChoices.add(entry.get("id").asText());
                    }
                    case "battle_choice","block_choice","condition_choice" -> {
                        assertEquals("はい\nいいえ",region.rawOcr());
                        var id=entry.get("id").asText();
                        switch(region.typeCandidates().getFirst()) {
                            case "battle_choice" -> battleChoices.add(id);
                            case "block_choice" -> blockChoices.add(id);
                            case "condition_choice" -> conditionChoices.add(id);
                            default -> throw new AssertionError(region.typeCandidates());
                        }
                    }
                    default -> panels++;
                }
            }
        }
        assertEquals(579,panels);
        assertEquals(Set.of("GBA-283","NGC-089","NGC-094"),blenderChoices);
        assertEquals(Set.of("GBA-006","GBA-050","GBA-063","GBA-271","GBA-273","GBA-303","NGC-044","NGC-077","NGC-079"),dialogueChoices);
        assertEquals(Set.of("GBA-161","GBA-168","GBA-173","GBA-179","GBA-210"),battleChoices);
        assertEquals(Set.of("GBA-285","NGC-095"),blockChoices);
        assertEquals(Set.of("NGC-097"),conditionChoices);
        Files.createDirectories(Path.of("../reports/s5-live"));
        json.writerWithDefaultPrettyPrinter().writeValue(Path.of("../reports/s5-live/layout-compatibility.json").toFile(),Map.of("images",456,"regions",panels,"geometryIndependentOfOcrSuccess",true,"frozenDetectorEquivalent",true));
    }
    @Test void changedTextRejectsLateCompletionWhileBackgroundAnimationDoesNotStarveIt() throws Exception {
        var state=state();state.newSession(1);var first=dialogue();state.observe(first,.984,10);var job=stableJob(state);assertNotNull(job);
        var animated=copy(first);animated.setRGB(0,0,first.getRGB(0,0)^0x00ffffff);state.observe(animated,.984,11);
        assertTrue(state.complete(job,engine.recognize(first)));assertEquals(0,state.snapshot().pending());
        var next=image("gba_testcase/Screenshot 2026-10-31 15-38-35.png");state.observe(next,.984,20);
        assertTrue(state.snapshot().regions().stream().allMatch(r->r.rawOcr().isEmpty()));
        assertFalse(state.complete(job,engine.recognize(first)));assertTrue(state.snapshot().pending()>0);
    }

    @Test void startupWindowsIgnoreTheWaitArrowAtEitherNativeHeight() throws Exception {
        double gain=.82;
        var source=image("ngc_testcase/Screenshot 2026-11-01 14-57-46.png");
        String expected=engine.recognize(source,gain).getFirst().rawOcr();
        assertFalse(expected.isBlank());
        for(int offset:List.of(0,-8)) {
            var unmarked=new BufferedImage(240,160,BufferedImage.TYPE_INT_RGB);
            unmarked.setRGB(16,112+offset,208,48,source.getRGB(16,112,208,48,null,0,208),0,208);
            for(int y=136+offset;y<152+offset;y++)for(int x=208;x<216;x++)unmarked.setRGB(x,y,0xffdddddd);
            var marked=copy(unmarked);
            for(int y=141+offset;y<146+offset;y++)for(int x=209;x<214;x++)
                marked.setRGB(x,y,x<212?0xffe00000:0xff303030);
            var state=state();
            state.newSession(1);
            state.observe(unmarked,gain,0);
            clock.addAndGet(100_000_000L);
            state.observe(marked,gain,100_000_000L);
            clock.addAndGet(50_000_000L);
            var job=state.job();
            assertNotNull(job,"The blinking arrow and its shadow must leave the generation unchanged.");
            assertTrue(state.complete(job,engine.recognize(job.image(),gain)));
            var region=state.snapshot().regions().getFirst();
            assertEquals(List.of(offset==0?"boot_dialog":"intro_dialog"),region.typeCandidates());
            assertEquals(112+offset,region.logicalBox()[1]);
            assertEquals(expected,region.rawOcr());
        }
    }

    @Test void clearingTextKeepsItsObservablePanelAndDisappearanceRemovesIt() throws Exception {
        var state=state();state.newSession(1);var first=dialogue();state.observe(first,.984,10);var job=stableJob(state);state.complete(job,engine.recognize(first));
        var empty=copy(first);for(int y=120;y<152;y++)for(int x=32;x<224;x++) {
            int rgb=first.getRGB(x,y);if(((rgb>>16)&255)<130 && ((rgb>>8)&255)<130 && (rgb&255)<130)empty.setRGB(x,y,first.getRGB(32,120));
        }
        state.observe(empty,.984,20);var emptyJob=stableJob(state);assertNotNull(emptyJob);state.complete(emptyJob,engine.recognize(empty));
        assertEquals(1,state.snapshot().regions().size());assertEquals("",state.snapshot().regions().getFirst().rawOcr());
        state.observe(new BufferedImage(240,160,BufferedImage.TYPE_INT_RGB),.984,30);assertTrue(state.snapshot().regions().isEmpty());
        assertFalse(state.complete(job,engine.recognize(first)));
    }
    @Test void sourceMappingAndRestartInvalidateIdenticalOldPixels() throws Exception {
        var state=state();var image=dialogue();state.newSession(1);state.observe(image,.984,10);var old=stableJob(state);
        state.reset(1,2);state.observe(image,.984,20);assertFalse(state.complete(old,engine.recognize(image)));
        var mapped=stableJob(state);state.newSession(2);state.observe(image,.984,30);assertFalse(state.complete(mapped,engine.recognize(image)));
        assertTrue(state.complete(stableJob(state),engine.recognize(image)));assertEquals(0,state.snapshot().pending());
    }
    @Test void manualMappingRejectsSizeAndDpiChanges() {
        var map=new LiveMapping(new Normalizer.Viewport(8,31,1200,800),.984,1216,839,96,true);
        assertTrue(map.matches(poll(1216,839,96)));assertFalse(map.matches(poll(1216,839,144)));assertFalse(map.matches(poll(1232,839,96)));
    }
    @Test void printingDefersOcrUntilTheLastTextChangeHasBeenStableFor150ms() throws Exception {
        var state=state();state.newSession(1);var first=dialogue();state.observe(first,.984,10);
        assertNull(state.job());clock.set(149_000_000L);assertNull(state.job());
        var next=copy(first);next.setRGB(32,120,0x222222);state.observe(next,.984,20);
        clock.set(298_000_000L);assertNull(state.job(),"Each new glyph restarts the wait");
        clock.set(299_000_000L);var job=state.job();assertNotNull(job);
        assertSame(next,job.image());assertTrue(state.complete(job,engine.recognize(next)));
        assertNull(state.job(),"An unchanged stable page is recognized once");
        assertEquals(20,state.snapshot().ready().getFirst().firstObservedNanos(),"Measurement includes the stability wait");
    }
    @Test void waitingArrowAndBackgroundAnimationDoNotResetTextStabilityOrClearResults() throws Exception {
        var state=state();state.newSession(1);var first=dialogue();
        // Use an observed empty cell, so this simulates an arrow blinking in a gap,
        // rather than drawing over a letter that really changed.
        for(int y=136;y<152;y++)for(int x=208;x<224;x++)first.setRGB(x,y,0xfff8f8f8);
        state.observe(first,.984,10);
        var blinking=copy(first);for(int y=141;y<147;y++)for(int x=218;x<222;x++)blinking.setRGB(x,y,0xffe00000);
        blinking.setRGB(0,0,0xff00ff00);clock.set(100_000_000L);state.observe(blinking,.984,20);
        clock.set(150_000_000L);var job=state.job();assertNotNull(job,"Cursor animation must not restart the wait");
        assertTrue(state.complete(job,engine.recognize(blinking)));
        var key=state.snapshot().ready().getFirst().key();
        clock.set(200_000_000L);state.observe(first,.984,30);
        assertEquals(key,state.snapshot().ready().getFirst().key());assertNull(state.job());
    }
    @Test void wholeFrameOcrWaitsForPrintingPanelsButRetainsOtherStableResults() throws Exception {
        var state=state();state.newSession(1);
        var first=image("gba_testcase/Screenshot 2026-10-31 16-07-07.png");state.observe(first,.984,10);
        var job=stableJob(state);assertNotNull(job);state.complete(job,engine.recognize(first));
        var next=copy(first);next.setRGB(120,16,0x222222);state.observe(next,.984,20);
        assertNull(state.job());assertTrue(state.snapshot().pending()>0);
        assertFalse(state.snapshot().ready().isEmpty(),"Other panels keep their recognized text");
        assertNotNull(stableJob(state));
    }
    private WindowCapture.Poll poll(int w,int h,int dpi) {return new WindowCapture.Poll(WindowCapture.Status.RUNNING,"",1,1,1,2,2,new BufferedImage(w,h,BufferedImage.TYPE_INT_RGB),List.of(),dpi);}
}

