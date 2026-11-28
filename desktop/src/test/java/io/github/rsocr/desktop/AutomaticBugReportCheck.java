package io.github.rsocr.desktop;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.rsocr.OcrEngine;
import io.github.rsocr.desktop.capture.LiveSession;
import javafx.application.Platform;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import javax.imageio.ImageIO;

/** Separate-JVM check of the image/live display hooks and queued immutable snapshots. */
public final class AutomaticBugReportCheck {
    private static Object get(Object app,String name) throws Exception {
        var f=DesktopApplication.class.getDeclaredField(name);f.setAccessible(true);return f.get(app);
    }
    private static void set(Object app,String name,Object value) throws Exception {
        var f=DesktopApplication.class.getDeclaredField(name);f.setAccessible(true);f.set(app,value);
    }
    private static void invoke(Object app,String name) throws Exception {
        var m=DesktopApplication.class.getDeclaredMethod(name);m.setAccessible(true);m.invoke(app);
    }
    private static <T> T onUi(Callable<T> call) throws Exception {
        var task=new FutureTask<>(call);Platform.runLater(task);return task.get(30,TimeUnit.SECONDS);
    }
    private static BufferedImage image(int color) {
        var image=new BufferedImage(240,160,BufferedImage.TYPE_INT_RGB);image.setRGB(8,120,color);return image;
    }
    private static List<OcrEngine.Region> regions(String text) {
        var glyph=new OcrEngine.CharacterResult(8,120,3,text,List.of(text),0,1);
        return List.of(new OcrEngine.Region(List.of("battle_prompt"),"battle_red",new int[]{0,112,136,48},1,
                text,"recognized",List.of(glyph)));
    }
    private static void showLive(DesktopApplication app,int id,String text,int color) throws Exception {
        var image=image(color);var regions=regions(text);
        var view=new LiveSession.View(42,id,3,id,"live",image,image,null,regions,List.of(),"diagnostics",null);
        set(app,"liveMode",true);set(app,"liveView",view);
        var presentation=(Presentation)get(app,"presentation");
        set(app,"livePanels",presentation.panels(regions,image));
        var show=DesktopApplication.class.getDeclaredMethod("showLiveResult",LiveSession.View.class);
        show.setAccessible(true);show.invoke(app,view);
    }
    private static List<Path> cases(Path root) throws Exception {
        try(var files=Files.list(root.resolve("bugreport"))){return files.sorted().toList();}
    }
    private static void require(boolean condition,String message) {if(!condition)throw new AssertionError(message);}

    public static void main(String[] args) throws Exception {
        Path root=Files.createTempDirectory(Path.of(".tools"),"auto-bugreport-").toAbsolutePath();
        System.setProperty("rsocr.project.root",root.toString());
        Platform.startup(()->Platform.setImplicitExit(false));
        DesktopApplication app=null;var gate=new CountDownLatch(1);
        try {
            app=onUi(()->{var application=new DesktopApplication();application.init();return application;});
            var application=app;
            var worker=(ExecutorService)get(app,"reportWorker");
            // Keep the writer busy so every subsequent frame must retain its own snapshot.
            worker.submit(()->{try{gate.await();}catch(InterruptedException e){Thread.currentThread().interrupt();}});
            onUi(()->{
                var session=(ImageSession)get(application,"session");var image=image(0x123456);
                long generation=session.begin(root.resolve("input.png"));session.imageReady(generation,image);
                set(application,"rawImage",image);invoke(application,"refresh");
                require(!(boolean)get(application,"savingBugReport"),"Loading image triggered a report");
                session.complete(generation,regions("未翻訳です"),1);invoke(application,"refresh");
                invoke(application,"refresh");
                showLive(application,101,"次のことば",0x234567);
                showLive(application,102,"別のことば",0x345678);
                showLive(application,103,"次のことば",0x456789);
                invoke(application,"saveBugReport");invoke(application,"saveBugReport");
                require((int)get(application,"pendingBugReports")==3,"Missing cases were dropped or duplicated while saving");
                return null;
            });
            gate.countDown();worker.submit(()->{}).get(30,TimeUnit.SECONDS);
            onUi(()->{require(!(boolean)get(application,"savingBugReport"),"Save flag was not cleared");return null;});
            var reports=cases(root);require(reports.size()==3,"Expected three automatic cases");
            var mapper=new ObjectMapper();var colors=new HashSet<Integer>();var ids=new HashSet<Integer>();
            for(var report:reports) {
                var context=mapper.readTree(report.resolve("context.json").toFile());
                require(context.path("trigger").asText().equals("missing_translation"),"Automatic trigger missing");
                require(context.path("missingTranslation").get(0).path("runs").size()==1,"Missing source span");
                var recognition=mapper.readTree(report.resolve("recognition.json").toFile());
                require(!recognition.path("displayPanels").isEmpty()&&!recognition.path("rawRegions").isEmpty(),"Published result missing");
                require(!Files.exists(report.resolve("INCOMPLETE.txt")),"Report incomplete");
                int color=ImageIO.read(report.resolve("original.png").toFile()).getRGB(8,120)&0xffffff;
                require((ImageIO.read(report.resolve("normalized.png").toFile()).getRGB(8,120)&0xffffff)==color,"Normalized snapshot changed");
                colors.add(color);
                if(context.path("mode").asText().equals("live"))ids.add(context.path("frameId").asInt());
            }
            require(colors.equals(Set.of(0x123456,0x234567,0x345678)),"Queued snapshots used later pixels");
            require(ids.equals(Set.of(101,102)),"Live frame identities changed");
            onUi(()->{invoke(application,"saveBugReport");invoke(application,"saveBugReport");return null;});
            worker.submit(()->{}).get(30,TimeUnit.SECONDS);
            onUi(()->null);
            reports=cases(root);require(reports.size()==4,"Manual save no longer works after automatic saves");
            long manual=0;
            for(var report:reports)if(mapper.readTree(report.resolve("context.json").toFile()).path("trigger").asText().equals("manual"))manual++;
            require(manual==1,"Manual repeat suppression changed");
            System.out.println("Automatic reports passed: image/live hooks, deduplication, queued frame pixels and IDs, manual save; "+root);
        } finally {
            gate.countDown();
            if(app!=null){var application=app;onUi(()->{application.stop();return null;});}
            Platform.exit();
        }
    }
}
