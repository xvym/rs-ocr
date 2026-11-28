package io.github.rsocr;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.*;
import java.util.stream.StreamSupport;

/** Shared offline pipeline, consuming only calibrated pixels and bundled assets. */
public final class OcrEngine {
    public record CharacterResult(int x,int y,int font,String raw,List<String> candidates,int distance,int runnerUpDistance) {}
    public record Region(List<String> typeCandidates, String variant, int[] logicalBox, double detectionScore,
                         String rawOcr,String status,List<CharacterResult> characters) {}
    private record Detected(JsonNode profile,JsonNode variant,double score) {}
    private final JsonNode profiles;
    private final TextBoxFade textBoxFade;
    private final PixelFont font;
    private final Map<String,JsonNode> labels=new HashMap<>();
    private final Map<String,JsonNode> sprites=new HashMap<>();
    private final Map<String,JsonNode> contexts=new HashMap<>();

    public OcrEngine(ObjectMapper mapper) throws IOException {
        font=new PixelFont(mapper);
        profiles=loadProfiles(mapper);
        textBoxFade=new TextBoxFade(profiles);
        try(var in=OcrEngine.class.getResourceAsStream("/ocr/labels.json")) {
            var resource=mapper.readTree(in);
            for(var label:resource.get("labels")) labels.put(label.get("id").asText(),label);
            for(var context:resource.get("contexts")) contexts.put(context.get("id").asText(),context);
        }
        try(var in=OcrEngine.class.getResourceAsStream("/ocr/sprites.json")) {
            for(var group:mapper.readTree(in).get("groups")) sprites.put(group.get("id").asText(),group);
        }
    }

    public static JsonNode loadProfiles(ObjectMapper mapper) throws IOException {
        try(var base=OcrEngine.class.getResourceAsStream("/ocr/regions.json");
            var additions=OcrEngine.class.getResourceAsStream("/ocr/expanded-profiles.json")) {
            var profiles=(ArrayNode)mapper.readTree(base).get("profiles");
            var expanded=mapper.readTree(additions);
            profiles.addAll((ArrayNode)expanded.get("profiles"));
            for(var profile:profiles) {
                var override=expanded.path("profile_overrides").path(profile.path("key").asText());
                override.fields().forEachRemaining(field->((ObjectNode)profile).set(field.getKey(),field.getValue()));
            }
            for(var shift:expanded.path("derived_profiles")) {
                var source=StreamSupport.stream(profiles.spliterator(),false)
                    .filter(p->p.path("key").equals(shift.path("source"))).findFirst().orElseThrow();
                var profile=(ObjectNode)source.deepCopy();
                boolean sameProfile=shift.path("key").equals(source.path("key"));
                if(!sameProfile) {
                    profile.set("key",shift.get("key"));
                    profile.set("name",shift.get("name"));
                    profile.set("order",shift.get("order"));
                }
                if(shift.has("requires_region"))profile.set("requires_region",shift.get("requires_region"));
                if(shift.has("source_variant")) {
                    var template=StreamSupport.stream(profile.path("variants").spliterator(),false)
                        .filter(v->v.path("id").equals(shift.path("source_variant"))).findFirst().orElseThrow();
                    profile.set("variants",mapper.createArrayNode().add(template));
                }
                int addedRows=shift.path("prepend_rows").asInt();
                int removedRows=shift.path("remove_last_rows").asInt();
                int dx=shift.path("dx").asInt(),dy=shift.path("dy").asInt(),width=shift.path("extra_width").asInt();
                int topShift=dy-16*addedRows;
                int height=16*(addedRows-removedRows);
                var rows=(ArrayNode)profile.get("rows");
                for(int row=0;row<removedRows;row++)rows.remove(rows.size()-1);
                for(int row=0;row<addedRows;row++) {
                    var first=(ArrayNode)rows.get(0).deepCopy();
                    for(var block:first)((ObjectNode)block).put("y",block.get("y").asInt()-16);
                    rows.insert(0,first);
                }
                for(var variant:profile.get("variants")) {
                    var roi=(ArrayNode)variant.get("detection_roi");
                    int center=roi.get(0).asInt()+roi.get(2).asInt()/2;
                    int middle=roi.get(1).asInt()+roi.get(3).asInt()/2;
                    var runs=(ArrayNode)variant.get("fixed_runs");
                    var middleRowRuns=new ArrayList<ArrayNode>();
                    for(int i=runs.size()-1;i>=0;i--) {
                        var run=(ArrayNode)runs.get(i);
                        int y=run.get(0).asInt();
                        if(y>=middle-16*removedRows&&y<middle){runs.remove(i);continue;}
                        // Extend the horizontal straight border and preserve both corner tiles.
                        shiftCoordinate(run,0,topShift+(y>=middle?height:0));
                        shiftCoordinate(run,1,dx+(run.get(1).asInt()>=center?width:0));
                        shiftCoordinate(run,2,dx+(run.get(2).asInt()>center?width:0));
                        if(addedRows>0&&y>=middle-16&&y<middle)middleRowRuns.add(run);
                    }
                    // Fill the vertical extension with straight side tiles from the frame interior.
                    for(int row=1;row<=addedRows;row++)for(var run:middleRowRuns) {
                        var copy=run.deepCopy();
                        shiftCoordinate(copy,0,16*row);
                        runs.add(copy);
                    }
                    for(var rectangle:List.of(roi,(ArrayNode)variant.get("window_allocation_box"))) {
                        shiftCoordinate(rectangle,0,dx);
                        shiftCoordinate(rectangle,1,topShift);
                        shiftCoordinate(rectangle,2,width);
                        shiftCoordinate(rectangle,3,height);
                    }
                    if(shift.has("variant"))((ObjectNode)variant).set("id",shift.get("variant"));
                }
                for(var row:profile.get("rows"))for(var block:row) {
                    var grid=(ObjectNode)block;
                    grid.put("x",grid.get("x").asInt()+dx);
                    grid.put("y",grid.get("y").asInt()+dy);
                    grid.put("right",grid.get("right").asInt()+dx+width);
                }
                if(sameProfile) {
                    for(var variant:profile.get("variants")) {
                        ((ObjectNode)variant).set("rows",rows);
                        ((ArrayNode)source.get("variants")).add(variant);
                    }
                } else profiles.add(profile);
            }
            return profiles;
        }
    }

    private static void shiftCoordinate(ArrayNode coordinates,int index,int offset) {
        coordinates.set(index,coordinates.get(index).asInt()+offset);
    }

    public static JsonNode rows(JsonNode profile,JsonNode variant) {
        return variant!=null&&variant.has("rows")?variant.get("rows"):profile.get("rows");
    }

    public static boolean requiredRegionPresent(JsonNode profile,List<Region> regions) {
        if(!profile.has("requires_region"))return true;
        String required=profile.get("requires_region").asText();
        return regions.stream().anyMatch(region->region.typeCandidates().contains(required));
    }

    private static int[] box(JsonNode n) {
        return new int[]{n.get(0).asInt(),n.get(1).asInt(),n.get(2).asInt(),n.get(3).asInt()};
    }
    private static int channel(int rgb,int shift) { return (rgb>>shift)&255; }

    private double score(BufferedImage image,JsonNode variant,double gain) { return score(image,variant,gain,List.of()); }

    private double score(BufferedImage image,JsonNode variant,double gain,List<int[]> covered) {
        var palette=new HashMap<Integer,int[]>();
        for(var p:variant.get("palette")) palette.put(p.get("index").asInt(),boxRgb(p.get("rgb888")));
        int good=0,total=0;
        int[] cornerGood=new int[4],cornerTotal=new int[4],rect=box(variant.get("detection_roi"));
        for(var run:variant.get("fixed_runs")) {
            int y=run.get(0).asInt();int[] color=palette.get(run.get(3).asInt());
            for(int x=run.get(1).asInt();x<run.get(2).asInt();x++) {
                boolean hidden=false;
                for(var cover:covered) if(x>=cover[0] && x<cover[0]+cover[2] && y>=cover[1] && y<cover[1]+cover[3]) { hidden=true;break; }
                if(hidden)continue;
                int rgb=image.getRGB(x,y);int distance=0;
                for(int c=0;c<3;c++) distance=Math.max(distance,Math.abs(channel(rgb,16-c*8)-(int)Math.round(color[c]*gain)));
                boolean matches=distance<=(gain<.9?48:12);
                if(matches) good++;
                int col=x<rect[0]+8?0:x>=rect[0]+rect[2]-8?1:-1;
                int row=y<rect[1]+8?0:y>=rect[1]+rect[3]-8?1:-1;
                if(col>=0 && row>=0) { int corner=row*2+col;cornerTotal[corner]++;if(matches)cornerGood[corner]++; }
                total++;
            }
        }
        if(variant.get("id").asText().startsWith("standard_"))
            for(int i=0;i<4;i++) if(cornerTotal[i]>0 && (double)cornerGood[i]/cornerTotal[i]<.8)return 0;
        return total<32?0:(double)good/total;
    }
    private static int[] boxRgb(JsonNode n) { return new int[]{n.get(0).asInt(),n.get(1).asInt(),n.get(2).asInt()}; }

    public List<Region> recognize(BufferedImage image) { return recognize(image,.984); }

    public List<Region> recognize(BufferedImage image,double gain) {
        if(image.getWidth()!=240 || image.getHeight()!=160) throw new IllegalArgumentException("识别器输入必须是 240×160。");
        image=textBoxFade.recover(image,gain);
        var detected=new ArrayList<Detected>();
        for(var p:profiles) {
            if(p.has("required_label")) {
                String id=p.get("required_label").asText();
                if(!readLabel(image,id,new ArrayList<>(),gain).equals(labels.get(id).get("text").asText()))continue;
            }
            if(p.has("required_context") && score(image,contexts.get(p.get("required_context").asText()),gain)<.92)continue;
            JsonNode best=null;double bestScore=0;
            for(var v:p.get("variants")) {
                double s=score(image,v,gain);
                if(s>bestScore) { best=v;bestScore=s; }
            }
            if(bestScore>=.92) detected.add(new Detected(p,best,bestScore));
        }
        // Upper windows can cover a border without covering the list text.
        // Recheck only declared occlusions, excluding those fixed pixels.
        for(var p:profiles) {
            if(!p.has("detection_occluders") || detected.stream().anyMatch(d->d.profile()==p))continue;
            var covered=new ArrayList<int[]>();
            for(var d:detected) for(var occluder:p.get("detection_occluders"))
                if(occluder.equals(d.profile().get("key")))covered.add(box(d.variant().get("detection_roi")));
            if(covered.isEmpty())continue;
            for(var extra:p.path("covered_detection_ignores"))covered.add(box(extra));
            JsonNode best=null;double bestScore=0;
            for(var v:p.get("variants")) { double s=score(image,v,gain,covered);if(s>bestScore) {best=v;bestScore=s;} }
            if(bestScore>=.92) {
                int before=detected.size();
                for(int i=0;i<detected.size();i++)if(detected.get(i).profile().path("requires_region").equals(p.path("key"))) {
                    before=i;
                    break;
                }
                detected.add(before,new Detected(p,best,bestScore));
            }
        }
        // Shared physical panels retain all valid purpose candidates.
        var results=new ArrayList<Region>();
        var used=new HashSet<String>();
        for(var d:detected) {
            String key=d.profile().get("key").asText();
            if(used.contains(key)||!requiredRegionPresent(d.profile(),results)) continue;
            if(key.equals("blender_message") && detected.stream().anyMatch(v->v.profile().get("key").asText().equals("battle_moves")) &&
                    detected.stream().anyMatch(v->v.profile().get("key").asText().equals("battle_move_meta")))continue;
            if(key.equals("block_flavors") && detected.stream().noneMatch(v->v.profile().get("key").asText().equals("block_title")))continue;
            if(Set.of("bag_description","bag_prompt").contains(key) && detected.stream().noneMatch(v->Set.of("bag_category","bag_list").contains(v.profile().get("key").asText())))continue;
            var types=new ArrayList<String>();types.add(key);
            if(key.equals("pc_pokemon_menu")) for(var other:detected)
                if(other.profile().get("key").asText().equals("save_summary") && Arrays.equals(box(d.variant().get("detection_roi")),box(other.variant().get("detection_roi")))) {
                    types.add("save_summary");used.add("save_summary");
                }
            if(key.equals("pc_item_menu") || key.equals("shop_menu")) {
                types.clear();types.add("pc_item_menu");types.add("shop_menu");used.addAll(types);
            }
            if(key.equals("battle_message") && detected.stream().anyMatch(v->v.profile().get("key").asText().equals("battle_prompt"))) used.add("battle_prompt");
            if(key.equals("bag_description") && detected.stream().anyMatch(v->v.profile().get("key").asText().equals("bag_prompt"))) used.add("bag_prompt");
            var chars=new ArrayList<CharacterResult>();
            StringBuilder text=new StringBuilder();
            var rows=rows(d.profile(),d.variant());
            for(var row:rows) {
                var line=new StringBuilder();
                for(var segment:row) {
                    // A dialogue owns the lower list slots while it is visible.
                    // Never sample its border/text as part of the underlying list.
                    if(coveredRow(segment,d.profile(),detected))continue;
                    String value=segment.has("label")?readLabel(image,segment.get("label").asText(),chars,gain):
                            segment.has("sprite")?readSprite(image,segment,chars,gain):readGrid(image,segment,key,chars,gain);
                    if(!value.isEmpty()) {
                        if(!line.isEmpty())line.append(segment.get("join").asText());
                        line.append(value);
                    }
                }
                if(!line.isEmpty()) { if(!text.isEmpty())text.append('\n');text.append(line); }
            }
            String value=text.toString();
            String status=rows.isEmpty()?"unsupported_layout":value.contains("�")?"unknown_glyph":"recognized";
            results.add(new Region(List.copyOf(types),d.variant().get("id").asText(),box(d.variant().get("detection_roi")),d.score(),value,status,List.copyOf(chars)));
        }
        return List.copyOf(results);
    }

    private static boolean coveredRow(JsonNode segment,JsonNode profile,List<Detected> detected) {
        if(!profile.has("row_occluders") || !segment.has("right"))return false;
        int left=segment.get("x").asInt(),top=segment.get("y").asInt(),right=segment.get("right").asInt();
        for(var other:detected) for(var type:profile.get("row_occluders")) {
            if(!type.asText().equals(other.profile().get("key").asText()))continue;
            int[] cover=box(other.variant().get("detection_roi"));
            if(left>=cover[0] && right<=cover[0]+cover[2] && top>=cover[1] && top+16<=cover[1]+cover[3])return true;
        }
        return false;
    }

    private static boolean foreground(int rgb,String mode) {
        int r=channel(rgb,16),g=channel(rgb,8),b=channel(rgb,0);
        return switch(mode) {
            case "light" -> Math.min(r,Math.min(g,b))>180;
            case "cyan" -> g>200 && b>200 && r<130;
            case "name" -> g>200 && b>200 && r<130 || r>190 && g>110 && g<190 && b<195;
            case "gender" -> r<100 && g>130 && b>150;
            case "gender_gba" -> r<140 && g>150 && b>180;
            case "orange" -> r>140 && g>100 && b<100;
            case "mixed" -> Math.max(r,Math.max(g,b))<130 || r>g+30 && r>b+30 && g<140 && b<140 || b>r+60 && b>g+60;
            default -> Math.max(r,Math.max(g,b))<130;
        };
    }

    private String readLabel(BufferedImage image,String id,List<CharacterResult> chars,double gain) {
        var label=labels.get(id);int[] rect=box(label.get("box"));
        int distance=0,on=0;
        for(int y=0;y<rect[3];y++) for(int x=0;x<rect[2];x++) {
            int rgb=image.getRGB(rect[0]+x,rect[1]+y);
            boolean actual;
            if(gain<.9 && id.equals("exp"))actual=channel(rgb,16)>110 && channel(rgb,8)>80 && channel(rgb,0)<130;
            else if(gain<.9 && label.get("color").asText().equals("light"))actual=
                    Math.min(channel(rgb,16),Math.min(channel(rgb,8),channel(rgb,0)))>(id.equals("experience")?110:135);
            else actual=foreground(rgb,label.get("color").asText());
            boolean expected=label.get("mask").get(y).asText().charAt(x)=='1';
            if(actual)on++;
            if(actual!=expected)distance++;
        }
        // A cleared caption is an observable empty field, not historical text.
        if(on==0)return "";
        String raw=distance<=(gain<.9?2:0)?label.get("text").asText():"�";
        chars.add(new CharacterResult(rect[0],rect[1],-1,raw,List.of(label.get("text").asText()),distance,-1));
        return raw;
    }

    public static final String HIDDEN_MACHINE_BADGE="ひでん";
    // The bag's two-cell badge uses a colored tile, rather than the row font.
    private static final int[] HIDDEN_MACHINE_MASK={0,0,0,0x50,0x50,0x834,0x5f64,0x3288,0x2588,0x2505,0x2515,0x4e5b,0x39f6,0,0,0};

    public static boolean hasHiddenMachineBadge(BufferedImage image,int left,int top) {
        for(int y=0;y<HIDDEN_MACHINE_MASK.length;y++) {
            int mask=0;
            for(int x=0;x<16;x++) {
                int rgb=image.getRGB(left+x,top+y),r=channel(rgb,16),g=channel(rgb,8),b=channel(rgb,0);
                if(r-g>50&&b-g>35)mask|=1<<(15-x);
            }
            if(mask!=HIDDEN_MACHINE_MASK[y])return false;
        }
        return true;
    }

    private String readGrid(BufferedImage image,JsonNode block,String key,List<CharacterResult> chars,double gain) {
        int left=block.get("x").asInt(),y=block.get("y").asInt(),right=block.get("right").asInt();
        int fontId=block.get("font").asInt(),advance=block.get("advance").asInt();
        String color=block.get("color").asText();
        if(color.equals("gender") && gain>=.9)color="gender_gba";
        boolean sel=false;
        var line=new StringBuilder();
        if(key.equals("bag_list") && left==120 && right==232) {
            var glyphs=new ArrayList<CharacterResult>();
            if(readSprite(image,"sel",213,y+4,glyphs,1).equals("SEL")) {sel=true;right=208;chars.addAll(glyphs);}
            if(hasHiddenMachineBadge(image,left,y)) {
                line.append(HIDDEN_MACHINE_BADGE);
                chars.add(new CharacterResult(left,y,-2,HIDDEN_MACHINE_BADGE,List.of(HIDDEN_MACHINE_BADGE),0,-1));
                left+=16;
            }
        }
        boolean dialogue=hasWaitArrow(key);
        String fixedText=block.path("fixed_text").asText();
        if(!fixedText.isEmpty()) {
            var fixed=new ArrayList<CharacterResult>();
            for(int i=0;i<fixedText.length();i++) {
                int x=left+i*advance;
                String expected=fixedText.substring(i,i+1);
                int distance=font.distanceTo(fontId,cellPixels(image,x,y,advance,color),advance,expected);
                if(distance>5)break;
                fixed.add(new CharacterResult(x,y,fontId,expected,List.of(expected),distance,-1));
            }
            if(fixed.size()==fixedText.length()&&fixed.stream().mapToInt(CharacterResult::distance).sum()<=9) {
                chars.addAll(fixed);
                return fixedText;
            }
        }
        for(int x=left;x+advance<=right;x+=advance) {
            if(dialogue&&waitArrow(image,x,y,advance)) {
                line.append(' ');
                continue;
            }
            int[] pixels=cellPixels(image,x,y,advance,color);
            var match=font.match(fontId,pixels,advance);
            String raw=match.distance()==0?match.candidates().getFirst():"�";
            line.append(raw);
            if(!raw.equals(" ")) chars.add(new CharacterResult(x,y,fontId,raw,match.candidates(),match.distance(),match.runnerUpDistance()));
        }
        String result=line.toString().strip().replaceAll(" *× *"," × ").replaceAll(" +"," ");
        if(sel)result+=" SEL";
        return block.path("compact").asBoolean()?result.replace(" ",""):result;
    }

    private static int[] cellPixels(BufferedImage image,int x,int y,int width,String color) {
        int[] pixels=new int[16];
        for(int dy=0;dy<16;dy++)for(int dx=0;dx<width;dx++)
            if(foreground(image.getRGB(x+dx,y+dy),color))pixels[dy]|=1 << (7-dx);
        return pixels;
    }

    public static boolean hasWaitArrow(String key) {
        return key.equals("field_dialog")||key.startsWith("battle_")||key.equals("blender_message")||
            key.equals("boot_dialog")||key.equals("intro_dialog")||key.equals("party_recovery");
    }

    public static boolean waitArrow(BufferedImage image,int x,int y,int width) {
        int red=0;
        for(int dy=0;dy<16;dy++)for(int dx=0;dx<width;dx++) {
            int rgb=image.getRGB(x+dx,y+dy);
            if(channel(rgb,16)>140&&channel(rgb,8)<80&&channel(rgb,0)<80&&++red>3)return true;
        }
        return false;
    }

    private String readSprite(BufferedImage image,JsonNode segment,List<CharacterResult> chars,double gain) {
        return readSprite(image,segment.get("sprite").asText(),segment.get("x").asInt(),segment.get("y").asInt(),chars,gain);
    }

    private String readSprite(BufferedImage image,String groupId,int left,int top,List<CharacterResult> chars,double gain) {
        var group=sprites.get(groupId);
        int best=Integer.MAX_VALUE,second=Integer.MAX_VALUE;
        var candidates=new ArrayList<String>();
        for(var template:group.get("templates")) {
            int cost=0,on=0,total=0;
            var mask=template.get("mask");var valid=template.get("valid");
            for(int y=0;y<mask.size();y++) for(int x=0;x<mask.get(y).asText().length();x++) {
                if(valid.get(y).asText().charAt(x)!='1')continue;
                int rgb=image.getRGB(left+x,top+y);
                boolean actual;
                if(group.get("id").asText().equals("types")) {
                    int r=channel(rgb,16),g=channel(rgb,8),b=channel(rgb,0);
                    actual=gain<.9?r>180 && g>180 && b>140:Math.min(r,Math.min(g,b))>230;
                } else actual=foreground(rgb,group.get("color").asText());
                if(actual)on++;total++;
                if(actual!=(mask.get(y).asText().charAt(x)=='1'))cost++;
            }
            // The second type slot can be an observable blank white panel.
            if(group.get("id").asText().equals("types") && on>total*.98)return "";
            if(cost<best) { second=best;best=cost;candidates.clear();candidates.add(template.get("text").asText()); }
            else if(cost==best)candidates.add(template.get("text").asText());
            else second=Math.min(second,cost);
        }
        String raw=best<=(gain<.9?2:0) && candidates.size()==1?candidates.getFirst():"�";
        chars.add(new CharacterResult(left,top,-2,raw,List.copyOf(candidates),best,second));
        return raw;
    }
}
