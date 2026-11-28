import com.fasterxml.jackson.databind.*;
import io.github.rsocr.*;
import io.github.rsocr.desktop.*;
import io.github.rsocr.desktop.capture.*;
import io.github.rsocr.desktop.translation.*;
import javax.imageio.ImageIO;
import java.nio.file.*;
import java.util.*;

class InvestigateNovember19 {
    static OcrEngine.Region region(String type,String raw) {
        return new OcrEngine.Region(List.of(type),"audit",new int[]{8,112,224,48},1,raw,"recognized",List.of());
    }
    static TranslationSession.Frame sequence(TranslationEngine engine,String type,String... texts) {
        var s=new TranslationSession(engine);
        TranslationSession.Frame f=null;
        for(var text:texts) f=s.translate(List.of(region(type,text)));
        return f;
    }
    public static void main(String[] args) throws Exception {
        var mapper=new ObjectMapper(); var engine=new TranslationEngine(mapper);
        var ocr=new OcrEngine(mapper); var layout=new LiveLayout(mapper);
        var results=new ArrayList<Object>();
        try(var dirs=Files.list(Path.of("bugreport"))) {
            for(var dir:dirs.filter(Files::isDirectory).filter(d->d.getFileName().toString().compareTo("case-20261119-092022")>=0).sorted().toList()) {
                var saved=mapper.readTree(dir.resolve("recognition.json").toFile());
                var context=mapper.readTree(dir.resolve("context.json").toFile());
                var image=ImageIO.read(dir.resolve("normalized.png").toFile());
                double gain=context.at("/mapping/gain").asDouble(.984);
                var detected=layout.locate(image,gain);
                var current=ocr.recognize(layout.textImage(image,detected,gain),gain);
                var probes=new LinkedHashMap<String,Object>();
                for(var game:List.of("both","ruby","sapphire")) {
                    var session=new TranslationSession(engine);session.configure(game,context.path("manualPlayer").asText());
                    probes.put(game,session.translate(current,image));
                }
                for(var r:current) if(r.typeCandidates().equals(List.of("battle_message")))
                    probes.put("same_text_as_field_dialog",sequence(engine,"field_dialog",r.rawOcr()));
                var row=new LinkedHashMap<String,Object>();
                row.put("case",dir.getFileName().toString());row.put("saved",saved.path("translation"));
                row.put("ocr",current);row.put("probes",probes);results.add(row);
            }
        }
        var traces=new LinkedHashMap<String,Object>();
        String intro="‥‥そうか！";
        traces.put("intro_confirm_then_ack",sequence(engine,"intro_dialog","Xvくん だね？",intro));
        traces.put("intro_confirm_blank_ack",sequence(engine,"intro_dialog","Xvくん だね？","",intro));
        traces.put("dad_previous_then_advice",sequence(engine,"field_dialog","じゃあね Xvさん！","パパ『さて‥‥"));
        traces.put("dad_previous_blank_advice",sequence(engine,"field_dialog","じゃあね Xvさん！","","パパ『さて‥‥"));
        var sceneImage=ImageIO.read(Path.of("bugreport/case-20261119-100036-344-12323659162708467442/normalized.png").toFile());
        var sceneSource=Files.readString(Path.of("desktop/src/main/java/io/github/rsocr/desktop/translation/DialogueScene.java"));
        var sceneFits=new ArrayList<Object>();
        for(int sy=-9;sy<67;sy++)for(int sx=-160;sx<80;sx++) {
            var groups=new LinkedHashMap<String,Object>();boolean valid=true;
            for(var name:List.of("WINDOW","CABINETS","PLANTS")) {
                var block=sceneSource.substring(sceneSource.indexOf("List<Pixel> "+name+"="));
                block=block.substring(0,block.indexOf("));")+3);
                var m=java.util.regex.Pattern.compile("new Pixel\\((\\d+),(\\d+),0x([A-Fa-f0-9]+)\\)").matcher(block);
                int seen=0,bad=0;
                while(m.find()) {
                    int x=sx+Integer.parseInt(m.group(1)),y=sy+Integer.parseInt(m.group(2));
                    if(x<0||x>=240||y<0||y>=112)continue;
                    seen++;int ref=Integer.parseInt(m.group(3),16),actual=sceneImage.getRGB(x,y);boolean near=true;
                    for(int shift:new int[]{16,8,0})if(Math.abs(((actual>>shift)&255)-((ref>>shift)&255)*.984)>16)near=false;
                    if(!near)bad++;
                }
                if(seen<3||bad>1)valid=false;
                groups.put(name,Map.of("visibleSamples",seen,"mismatches",bad));
            }
            if(valid)sceneFits.add(Map.of("x",sx,"y",sy,"groups",groups));
        }
        var cursor=new ArrayList<Object>();
        var image=ImageIO.read(Path.of("bugreport/case-20261119-094658-957-9791168147045576318/normalized.png").toFile());
        var mask=mapper.readTree(Path.of("desktop/src/main/resources/cursors.json").toFile()).path("battle_arrow");
        for(int y:new int[]{120,136})for(int x:new int[]{144,192,200}) {
            var rows=new ArrayList<Integer>();var differences=new ArrayList<Object>();
            for(int dy=0;dy<16;dy++) { int bits=0;
                for(int dx=0;dx<8;dx++) {int c=image.getRGB(x+dx,y+dy);boolean fg=((c>>16)&255)<130&&((c>>8)&255)<130&&(c&255)<130;
                    if(fg)bits|=1<<(7-dx);
                    if(fg!=((mask.get(dy).asInt()&(1<<(7-dx)))!=0))differences.add(List.of(dx,dy,c&0xFFFFFF));
                }rows.add(bits);
            }cursor.add(Map.of("x",x,"y",y,"observedRows",rows,"differences",differences));
        }
        for(int dy=0;dy<16;dy++)for(int dx=0;dx<8;dx++)image.setRGB(192+dx,120+dy,image.getRGB(192,120));
        var cleaned=ocr.recognize(layout.textImage(image,layout.locate(image,.984),.984),.984);
        traces.put("cursor_cell_192_removed",new TranslationSession(engine).translate(cleaned,image));
        var data=mapper.readTree(Path.of("desktop/target/generated-resources/translation/runtime.json").toFile());
        var shorts=new ArrayList<Object>();
        for(var source:data.path("dialogueWindows")) {
            if(!source.path("game").asText().equals("ruby"))continue;
            for(var w:source.path("windows")) {
                var lines=new ArrayList<String>();w.path("lines").forEach(l->lines.add(l.asText()));
                var raw=String.join("\n",lines);String literals=raw.replaceAll("\uE000[^\uE001]+\uE001","");
                long identifying=literals.codePoints().filter(Character::isLetterOrDigit).count();
                if(identifying>=4||w.path("standalone").asBoolean())continue;
                String display=raw.replace("\uE000PLAYER\uE001","Xv").replace("\uE000RIVAL\uE001","ハルカ").replace("\uE000KUN\uE001","くん");
                var frame=sequence(engine,source.path("type").asText(),display);
                shorts.add(Map.of("qid",source.path("qid").asText(),"type",source.path("type").asText(),"position",w.path("position").asInt(),"text",display,"parts",w.path("parts"),"frame",frame));
            }
        }
        Path out=Path.of("reports/bugreport-20261119/replay.json");Files.createDirectories(out.getParent());
        mapper.writerWithDefaultPrettyPrinter().writeValue(out.toFile(),Map.of("resourceVersion",engine.resourceVersion(),"cases",results,"controlledTraces",traces,"cursorCells",cursor,"clippedSceneAnchorFits",sceneFits,"shortWindowsRuby",shorts));
        Path probeFile=out.getParent().resolve("corpus-probes.json");
        if(Files.exists(probeFile)) {
            var corpusResults=new ArrayList<Object>();
            for(var probe:mapper.readTree(probeFile.toFile())) {
                String raw=probe.path("raw").asText(),type=probe.path("type").asText();
                corpusResults.add(Map.of("probe",probe,"battle",sequence(engine,type,raw),"field",sequence(engine,"field_dialog",raw)));
            }
            mapper.writerWithDefaultPrettyPrinter().writeValue(out.getParent().resolve("corpus-replay.json").toFile(),Map.of("resourceVersion",engine.resourceVersion(),"results",corpusResults));
        }
        System.out.println("Saved "+results.size()+" cases and "+shorts.size()+" short-window probes to "+out);
    }
}
