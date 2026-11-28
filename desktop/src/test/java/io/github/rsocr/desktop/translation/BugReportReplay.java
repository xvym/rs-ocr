package io.github.rsocr.desktop.translation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.rsocr.OcrEngine;
import io.github.rsocr.desktop.Presentation;
import io.github.rsocr.desktop.capture.LiveLayout;
import javax.imageio.ImageIO;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Run the packaged recognition, translation and display allocation on saved F1 frames. */
public final class BugReportReplay {
    private record Unit(String raw, String chinese, String reason, List<String> sourceQids) {}
    private record Region(String type, String status, List<Unit> units) {}
    private record Case(String name, String status, int translated, int displayed, List<Region> regions) {}
    private record Expected(String timestamp,String type,String sourceSuffix,String chinese,Integer... predecessors) {}
    private record Check(String name,String mode,String type,String chinese,List<String> sourceQids) {}
    private static final List<Expected> EXPECTED=List.of(
        new Expected("004918-461","field_dialog","gOtherText_ContainsMove","里面包含了\n怪力。"),
        new Expected("004922-150","field_dialog","gOtherText_ContainsMove","要将怪力教授给\n宝可梦吗？"),
        new Expected("004927-995","party_recovery","gOtherText_WantsToLearn","巨沼怪想要学习\n怪力。"),
        new Expected("004930-731","party_recovery","gOtherText_WantsToLearn","但是，巨沼怪最多只能\n学习四个招式。"),
        new Expected("004932-376","party_recovery","gOtherText_WantsToLearn","为了学习怪力，\n要忘记其他的招式吗？"),
        new Expected("004934-740","party_recovery","gOtherText_WhichMoveToForget2","要忘记哪个招式呢？"),
        new Expected("004947-066","party_recovery","gOtherText_ForgetMove123_2","1，2，... ... ... 砰！"),
        new Expected("004948-915","party_recovery","gOtherText_ForgetMove123_2","巨沼怪忘记了泥巴射击。"),
        new Expected("004950-319","party_recovery","gOtherText_ForgetMove123_2","然后..."),
        new Expected("004951-916","party_recovery","gOtherText_LearnedMove","巨沼怪学会了\n怪力！"),
        new Expected("005140-225","field_dialog","LavaridgeTown_Text_16C174","我本来想把它埋在\n温泉旁的热沙子里来孵化。但这样\n好像还不够..."),
        new Expected("005140-380","field_dialog","LavaridgeTown_Text_16C174","我本来想把它埋在\n温泉旁的热沙子里来孵化。但这样\n好像还不够..."),
        new Expected("005340-332","field_dialog","Text_1A1102","想要为你得到的铁哑铃\n取个昵称吗？"),
        new Expected("005513-049","intro_dialog","gBirchSpeech_ThisIsPokemon","“精灵宝可梦”...\n也就是宝可梦。"),
        new Expected("005520-981","intro_dialog","gBirchSpeech_WorldInhabitedByPokemon","人类与宝可梦共同生活"),
        new Expected("005528-107","intro_dialog","gBirchSpeech_AndYouAre","那么，请问你是？"),
        new Expected("005531-109","intro_dialog","gBirchSpeech_AreYouBoyOrGirl","你是男孩子？\n还是女孩子呢？"),
        new Expected("005533-555","intro_dialog","gBirchSpeech_WhatsYourName","好的。\n你叫什么名字？"),
        new Expected("005550-071","intro_dialog","gBirchSpeech_SoItsPlayer","原来是Xv啊？"),
        new Expected("005713-624","pc_item_description","gMenuText_GoBackToPrev","返回至上一级\n菜单。"),
        new Expected("005833-255","field_dialog","Text_1733AF","我...\n我从爸爸小田卷博士那里\n听说过你"),
        new Expected("012211-044","field_dialog","Text_17C0BC","如果你带着中毒的宝可梦走动，\n它会因中毒流失体力直到倒下。\n带上一些解毒药吧。"),
        new Expected("012119-970","field_dialog","PetalburgCity_House1_Text_17BB4A","唉..."),
        new Expected("012408-129","battle_message","BattleText_ComeBackSingle2","蛇纹熊，回来吧！"),
        new Expected("005149-405","field_dialog","LavaridgeTown_Text_16C33C","既然这样，那...",990),
        new Expected("005553-686","intro_dialog","gBirchSpeech_AhOkayYouArePlayer","啊，原来是这样！",2134),
        new Expected("005555-247","intro_dialog","gBirchSpeech_AhOkayYouArePlayer","你就是即将搬到我家乡\n未白镇的Xv吧！\n我明白了！",2134,2140),
        new Expected("010543-575","field_dialog","Route103_Text_16D5B6","呀，你好，Xv！",1898),
        new Expected("011936-290","field_dialog","PetalburgCity_PokemonCenter_1F_Text_1B1FA3","哦，不会吧，真的吗？",6146),
        new Expected("012016-864","field_dialog","OldaleTown_PokemonCenter_2F_Text_1A4B59","欢迎再次光临。",6464,6486,6495),
        new Expected("012026-303","field_dialog","OldaleTown_PokemonCenter_2F_Text_1A4B59","欢迎再次光临。",6527,6549,6558),
        new Expected("012453-130","field_dialog","PetalburgCity_Gym_Text_17A2A4","爸爸：那么...",8400),
        new Expected("092022-815","intro_dialog","gBirchSpeech_AhOkayYouArePlayer","啊，原来是这样！",328,329),
        new Expected("093009-916","field_dialog","LittlerootTown_BrendansHouse_1F_Text_172531",null),
        new Expected("094658-957","battle_action","BattleText_MenuOptions","包包"),
        new Expected("100036-344","field_dialog","PetalburgCity_House1_Text_17BB4A","唉..."),
        new Expected("100122-968","field_dialog","PetalburgCity_Gym_Text_179DF6","爸爸：嗯？"),
        new Expected("100345-111","field_dialog","PetalburgCity_Gym_Text_17A2A4","爸爸：那么...",9739),
        new Expected("100927-041","battle_message","PetalburgWoods_Text_195202","我有这么多宝可梦，\n却赢不了..."),
        new Expected("101024-186","battle_message","BattleText_MadeAsleep","野生的蘑蘑菇的孢子\n让水跃鱼睡着了！"),
        new Expected("101123-372","field_dialog","PetalburgWoods_Text_194EE8","嗯？你以为你在做什么？\n啥，你要保护他？"),
        new Expected("101125-366","field_dialog","PetalburgWoods_Text_194EE8","就算是小孩子，\n任何得罪了海洋队的人\n都没有好果子吃！"),
        new Expected("101126-661","field_dialog","PetalburgWoods_Text_194EE8","来吧，和我对战！"),
        new Expected("101200-880","battle_message","PetalburgWoods_Text_194F83","开玩笑的吧！你这么厉害！"),
        new Expected("101206-774","field_dialog","PetalburgWoods_Text_194FA4","哼...你胆子可不小，\n竟敢插手海洋队的事儿！"),
        new Expected("101207-867","field_dialog","PetalburgWoods_Text_194FA4","来和我再打一场吧！"),
        new Expected("101209-464","field_dialog","PetalburgWoods_Text_194FA4","我倒是想这么说，\n但我没宝可梦拿来用了..."),
        new Expected("101211-024","field_dialog","PetalburgWoods_Text_194FA4","而且，嘿，\n我们海洋队也在卡那兹市\n寻找着某样东西。"),
        new Expected("101212-189","field_dialog","PetalburgWoods_Text_194FA4","今天就先放过你吧！"),
        new Expected("101222-919","field_dialog","PetalburgWoods_Text_19510A","那个海洋队的小混混\n不是说他们也在找卡那兹市的\n什么东西吗？",12469),
        new Expected("150947-655","party_field_action","gMoveNames.249","碎岩"),
        new Expected("151109-801","party_recovery","gOtherText_ReceivedTheThingFrom","从蛇纹熊那里\n取走了攻击增强剂。"),
        new Expected("151610-187","battle_message","BattleText_HitMulti","击中了1次！"),
        new Expected("152124-527","battle_message","BattleText_SingleWantToBattle1","野餐女孩 梢\n前来挑战了！"),
        new Expected("152129-311","battle_message","BattleText_SentOutSingle1","野餐女孩 梢派出了\n蘑蘑菇！"),
        new Expected("152130-396","battle_message","BattleText_SentOutSingle6","上吧！力壮鸡！"));

    public static void main(String[] args) throws Exception {
        if (args.length!=2) throw new IllegalArgumentException("用法: BugReportReplay <现场目录> <报告路径>");
        Path reports=Path.of(args[0]),output=Path.of(args[1]).toAbsolutePath();
        var json=new ObjectMapper();
        var ocr=new OcrEngine(json);
        var layout=new LiveLayout(json);
        var engine=new TranslationEngine(json);
        var presentation=new Presentation(json);
        var renderer=new TranslationPresentation();
        var samples=new ArrayList<Case>();
        var checks=new ArrayList<Check>();
        try(var dirs=Files.list(reports)) {
            for(var dir:dirs.filter(Files::isDirectory).filter(p->p.getFileName().toString().startsWith("case-")).sorted().toList()) {
                String name=dir.getFileName().toString();
                var expected=EXPECTED.stream().filter(check->name.startsWith("case-20261119-"+check.timestamp()+"-")).findFirst().orElse(null);
                Path png=dir.resolve("normalized.png"), context=dir.resolve("context.json");
                if(Files.exists(dir.resolve("INCOMPLETE.txt"))||!Files.isRegularFile(png)||!Files.isRegularFile(context)) {
                    if(expected!=null)throw new AssertionError(name+" 缺少已核对的现场图片或设置");
                    samples.add(new Case(name,"snapshot_unavailable",0,0,List.of()));
                    continue;
                }
                var settings=json.readTree(context.toFile());
                var image=ImageIO.read(png.toFile());
                double gain=settings.at("/mapping/gain").asDouble(.984);
                var located=layout.locate(image,gain);
                var raw=ocr.recognize(layout.textImage(image,located,gain),gain);
                if(raw.size()!=located.size())throw new AssertionError(name+" 窗口检测和识别数量不同");
                for(int i=0;i<raw.size();i++) {
                    var recognized=raw.get(i);
                    var detected=located.get(i);
                    if(!recognized.typeCandidates().equals(detected.typeCandidates())||!recognized.variant().equals(detected.variant())||
                        !java.util.Arrays.equals(recognized.logicalBox(),detected.logicalBox()))
                        throw new AssertionError(name+" 窗口检测和识别结果不同："+recognized.typeCandidates());
                }
                var session=new TranslationSession(engine);
                session.configure(settings.path("game").asText("both"),settings.path("manualPlayer").asText());
                var frame=session.translate(raw,image);
                var panels=renderer.apply(presentation.panels(raw,image),frame);
                if(expected!=null) {
                    if(expected.timestamp().equals("005555-247")&&settings.path("manualPlayer").asText().isEmpty()&&
                        frame.regions().stream().filter(region->region.key().equals(expected.type())).flatMap(region->region.units().stream())
                            .noneMatch(unit->!unit.translated()&&"original_dialogue_player_required".equals(unit.reason())))
                        throw new AssertionError(name+" 无姓名的单帧应该等待确认，不能猜填");
                    var checkedFrame=frame;
                    var checkedPanels=panels;
                    if(expected.predecessors().length>0) {
                        var saved=json.readTree(dir.resolve("recognition.json").toFile());
                        session.reset();
                        replayPredecessors(name,settings,saved,expected,session);
                        checkedFrame=session.translate(raw,image);
                        checkedPanels=renderer.apply(presentation.panels(raw,image),checkedFrame);
                    }
                    checks.add(requireOriginal(name,expected,checkedFrame,checkedPanels));
                }
                var regions=new ArrayList<Region>();
                for(int i=0;i<raw.size();i++) {
                    var region=frame.regions().get(i);
                    var units=region.units().stream().map(u->new Unit(u.unit().raw(),u.chinese(),u.reason(),u.sourceQids())).toList();
                    regions.add(new Region(region.key(),raw.get(i).status(),units));
                }
                var units=regions.stream().flatMap(region->region.units().stream()).toList();
                int translated=(int)units.stream().filter(unit->unit.chinese()!=null).count();
                int displayed=panels.stream().mapToInt(panel->panel.translations().size()).sum();
                String status=raw.isEmpty()?"layout_not_detected":units.isEmpty()?"no_visible_text":translated!=displayed?"display_mapping_gap":
                    translated==0?"retained":translated==units.size()?"translated":"partially_retained";
                samples.add(new Case(name,status,translated,displayed,regions));
            }
        }
        var outcomes=new TreeMap<String,Integer>();
        var retainedReasons=new TreeMap<String,Integer>();
        for(Case sample:samples) {
            outcomes.merge(sample.status(),1,Integer::sum);
            for(Region region:sample.regions())for(Unit unit:region.units())if(unit.chinese()==null)
                retainedReasons.merge(unit.reason(),1,Integer::sum);
        }
        Files.createDirectories(output.getParent());
        json.writerWithDefaultPrettyPrinter().writeValue(output.toFile(),Map.of("schemaVersion",2,
            "scope","independent_saved_frames","resourceVersion",engine.resourceVersion(),
            "outcomes",outcomes,"retainedReasons",retainedReasons,"cases",samples,"verifiedTranslations",checks));
        System.out.println("已回放 "+samples.size()+" 份现场，明细保存至 "+output);
        if(outcomes.containsKey("display_mapping_gap"))throw new AssertionError("存在已匹配但缺少显示块的译文");
    }

    private static void replayPredecessors(String name,JsonNode settings,JsonNode saved,Expected expected,TranslationSession session) {
        JsonNode key=null;
        for(var ready:saved.path("ready"))if(ready.at("/key/region").asText().equals(expected.type()))key=ready.path("key");
        if(key==null)throw new AssertionError(name+" 缺少保存时已接受的识别帧");
        long previous=-1;
        for(int generation:expected.predecessors()) {
            if(generation<=previous||generation>=key.path("generation").asLong())throw new AssertionError(name+" 前序帧顺序无效");
            previous=generation;
            String text=null;
            for(var event:settings.at("/liveMetricsCollectedAfterRequest/events")) {
                if(event.path("generation").asInt()!=generation||event.path("session").asLong()!=key.path("session").asLong()||
                    event.path("mappingGeneration").asLong()!=key.path("mapping").asLong()||
                    !event.path("region").asText().equals(expected.type())||!event.path("status").asText().equals("recognized"))continue;
                text=event.path("rawJapanese").asText();
            }
            if(text==null)throw new AssertionError(name+" 缺少已核对的前序识别帧："+generation);
            session.translate(List.of(new OcrEngine.Region(List.of(expected.type()),"recorded",new int[]{8,112,224,48},1,text,"recognized",List.of())));
        }
    }

    private static Check requireOriginal(String name,Expected expected,TranslationSession.Frame frame,List<Presentation.Panel> panels) {
        var units=frame.regions().stream().filter(region->region.key().equals(expected.type())).flatMap(region->region.units().stream()).toList();
        if(expected.chinese()==null) {
            var retained=units.stream().filter(u->u.unit().raw().equals("ママ『Xv")).findFirst().orElseThrow();
            if(retained.translated()||!retained.reason().equals("original_dialogue_source_ambiguous")||
                !retained.sourceQids().stream().anyMatch(qid->qid.endsWith(expected.sourceSuffix()))||
                !retained.sourceQids().stream().anyMatch(qid->qid.endsWith("LittlerootTown_MaysHouse_1F_Text_172574"))||
                panels.stream().filter(p->p.key().equals(expected.type())).anyMatch(p->!p.translations().isEmpty()))
                throw new AssertionError(name+" 未保留有不同原译文的短句");
            return new Check(name,"ambiguous_original_retained",expected.type(),null,retained.sourceQids());
        }
        var matching=units.stream().filter(unit->expected.chinese().equals(unit.chinese())&&
            unit.sourceQids().stream().anyMatch(qid->qid.endsWith(expected.sourceSuffix()))).findFirst().orElse(null);
        if(matching==null)throw new AssertionError(name+" 未输出已核对的原译文："+expected.chinese()+"；当前："+
            units.stream().map(unit->unit.translated()?unit.chinese():unit.reason()).toList());
        if(panels.stream().filter(panel->panel.key().equals(expected.type())).flatMap(panel->panel.translations().stream())
            .noneMatch(block->block.text().equals(expected.chinese())))throw new AssertionError(name+" 原译文未显示");
        return new Check(name,expected.predecessors().length==0?"independent_frame":"recorded_predecessors",expected.type(),expected.chinese(),matching.sourceQids());
    }
}
