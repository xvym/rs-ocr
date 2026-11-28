package io.github.rsocr.desktop.translation;

import io.github.rsocr.OcrEngine;
import io.github.rsocr.desktop.Presentation.Box;
import io.github.rsocr.desktop.SummaryMoveSelection;
import java.awt.image.BufferedImage;
import java.util.*;

/** Identity belongs to a capture session. Only accepted current frames can teach it. */
public final class TranslationSession {
    public record Player(String raw,String source) {}
    public record RegionResult(String key,String raw,List<TranslationEngine.Result> units) {}
    public record Frame(String game,List<RegionResult> regions,Player player,String manualPlayer,String automaticPlayer,String resourceVersion) {}
    private final TranslationEngine engine;
    private String game="both",manual="",automatic="",confirmedIntroName="";
    private List<String> cacheKey=List.of();private Frame cached;
    private DialogueWindows.Observed dialogue=DialogueWindows.Observed.EMPTY;
    private DialogueScene dialogueScene=DialogueScene.NONE;
    private Map<DialogueWindows.Position,DialogueWindows.PageProgress> previousDialoguePositions=Map.of();
    private String dialogueRaw="",dialogueType="",moveList="",moveDescription="",selectedMove="";
    private Player dialoguePlayer;
    private long dialogueGapStarted=-1;
    private boolean dialogueRegionLost;
    private final ArrayDeque<Map<String,Object>> dialogueHistory=new ArrayDeque<>();
    private static final long MAX_DIALOGUE_GAP_NANOS=2_000_000_000L;
    public TranslationSession(TranslationEngine engine) {this.engine=engine;}
    public synchronized void configure(String game,String manual) {
        if(!Set.of("both","ruby","sapphire").contains(game))throw new IllegalArgumentException("请选择游戏版本");
        manual=manual.strip();if(manual.codePointCount(0,manual.length())>5||manual.matches("(?s).*[\\[\\]{}\\\\�\\p{Cntrl}\\s].*"))throw new IllegalArgumentException("玩家名请填 1～5 个当前游戏字符，或留空");
        if(!this.game.equals(game))reset();this.game=game;this.manual=manual;cached=null;
    }
    public synchronized void reset() {
        automatic="";confirmedIntroName="";resetLayout();dialogueHistory.clear();
    }
    public synchronized void resetLayout() {
        cacheKey=List.of();cached=null;clearDialogue("layout_reset");moveList="";moveDescription="";selectedMove="";
    }
    public synchronized List<Map<String,Object>> dialogueDiagnostics() {return List.copyOf(dialogueHistory);}
    private void dialogueEvent(Map<String,Object> event) {
        if(dialogueHistory.size()==64)dialogueHistory.removeFirst();
        dialogueHistory.addLast(event);
    }
    private void clearDialogue(String cause) {
        if(!dialogueType.isEmpty())dialogueEvent(Map.of("event","reset","cause",cause,"type",dialogueType));
        dialogueRaw="";dialogueType="";dialoguePlayer=null;dialogue=DialogueWindows.Observed.EMPTY;
        dialogueScene=DialogueScene.NONE;
        previousDialoguePositions=Map.of();
        dialogueGapStarted=-1;
        dialogueRegionLost=false;
    }
    private void interruptDialogue(long now,String cause) {
        if(dialogueGapStarted<0) {
            dialogueGapStarted=now;
            if(!dialogueType.isEmpty())dialogueEvent(Map.of("event","interruption","cause",cause,"type",dialogueType));
        }
        if(now-dialogueGapStarted>MAX_DIALOGUE_GAP_NANOS)clearDialogue("interruption_expired");
    }
    public synchronized Player player(Collection<String> current) {
        var names=new HashSet<>(current);if(names.size()==1)return new Player(names.iterator().next(),"current_frame");
        if(names.size()>1)return null;
        if(!manual.isEmpty())return new Player(manual,"manual");if(!automatic.isEmpty())return new Player(automatic,"session_memory");return null;
    }
    public synchronized Frame translate(List<OcrEngine.Region> regions) {return translate(regions,null);}
    public synchronized Frame translate(List<OcrEngine.Region> regions,BufferedImage image) {
        return translate(regions,image,System.nanoTime());
    }
    synchronized Frame translate(List<OcrEngine.Region> regions,BufferedImage image,long now) {
        observeMove(regions,image);
        var field=region(regions,"field_dialog");
        if(field==null)field=region(regions,"blender_message");
        if(field==null)field=region(regions,"intro_dialog");
        if(field==null)field=region(regions,"battle_message");
        boolean dialogueVisible=field!=null&&!field.status().equals("pending")&&!field.rawOcr().isBlank();
        if(field!=null&&!dialogueType.isEmpty()&&!dialogueType.equals(field.typeCandidates().getFirst()))clearDialogue("window_changed");
        if(!dialogueVisible) {
            boolean otherScreen=field==null&&!regions.isEmpty()&&regions.stream().noneMatch(r->
                (dialogueType.equals("field_dialog")&&r.typeCandidates().getFirst().equals("field_dialog_choice"))||
                (dialogueType.equals("battle_message")&&r.typeCandidates().getFirst().startsWith("battle_")));
            if(otherScreen)clearDialogue("other_screen");
            else {
                interruptDialogue(now,field==null?"no_region":field.status().equals("pending")?"pending":"blank_text");
                if(field==null&&!dialogueRegionLost) {
                    dialogueRegionLost=true;
                    if(!dialogueType.isEmpty())dialogueEvent(Map.of("event","region_missing","type",dialogueType));
                }
            }
        } else if(dialogueGapStarted>=0&&now-dialogueGapStarted>MAX_DIALOGUE_GAP_NANOS)clearDialogue("interruption_expired");
        var scene=field==null?DialogueScene.NONE:engine.dialogueWindows.sceneFor(field.rawOcr(),field.typeCandidates().getFirst(),image);
        var key=new ArrayList<String>();key.add(selectedMove);
        key.add(scene.name());
        regions.forEach(r->key.add(r.typeCandidates()+"\u0000"+r.status()+"\u0000"+r.rawOcr()));
        if(cached!=null&&cacheKey.equals(key))return cached;
        var outputs=new ArrayList<RegionResult>();var players=new HashSet<String>();
        if(dialogueVisible) {
            String type=field.typeCandidates().getFirst();
            if(!type.equals(dialogueType))clearDialogue("window_changed");
            if(!field.status().equals("pending")) {
                Player fallback=!manual.isEmpty()?new Player(manual,"manual"):
                    type.equals("intro_dialog")&&!confirmedIntroName.isEmpty()?new Player(confirmedIntroName,"intro_name_confirmation"):null;
                boolean changed=!field.rawOcr().equals(dialogueRaw);
                boolean sceneChanged=scene!=dialogueScene;
                boolean resumed=dialogueGapStarted>=0;
                dialogueGapStarted=-1;
                if(changed)previousDialoguePositions=dialogue.positions();
                else if(sceneChanged||resumed)previousDialoguePositions=Map.of();
                if(changed||sceneChanged||resumed||!Objects.equals(fallback,dialoguePlayer)) {
                    if(sceneChanged&&scene!=DialogueScene.NONE&&dialogueScene!=DialogueScene.NONE)previousDialoguePositions=Map.of();
                    dialogue=engine.dialogueWindows.observe(field.rawOcr(),type,game,previousDialoguePositions,engine,fallback,scene,dialogueRegionLost);
                    if(!dialogue.candidateQids().isEmpty()||!dialogue.excludedCandidates().isEmpty()||!previousDialoguePositions.isEmpty())
                        dialogueEvent(Map.of("event","match","type",type,"sourceCandidates",dialogue.candidateQids(),
                            "rejected",dialogue.excludedCandidates(),"selection",dialogue.selection(),"afterInterruption",resumed,
                            "predecessors",previousDialoguePositions.keySet().stream().map(Object::toString).sorted().toList(),
                            "retainedReason",dialogue.retainedReason()==null?"":dialogue.retainedReason()));
                    dialogueRaw=field.rawOcr();dialogueType=type;dialoguePlayer=fallback;
                    dialogueScene=scene;
                    dialogueRegionLost=false;
                }
            }
        }
        for(var r:regions) {
            var units=new ArrayList<TranslationEngine.Result>();
            if(!r.status().equals("pending")&&!r.rawOcr().isBlank()) {
                var types=r.typeCandidates();String type=types.getFirst();
                if(types.size()>1&&types.contains("pc_pokemon_menu")&&r.rawOcr().equals("ポケモンを つれていく\nポケモンを あずける\nボックスを せいりする\nさようなら"))types=List.of("pc_pokemon_menu");
                for(var parsed:VisibleUnits.split(r.rawOcr(),types)) {
                    var u=parsed;
                    if(type.equals("summary_move_description")&&"move_description".equals(u.kind())&&!selectedMove.isEmpty()) {
                        u=new VisibleUnits.Unit(u.raw(),u.start(),u.end(),u.searchText(),u.kind(),List.of(new VisibleUnits.Field("visible_move",selectedMove)));
                    }
                    var result=engine.lookup(u,type,game);
                    if(r==field&&!dialogue.candidateQids().isEmpty()&&("no_reviewed_visible_window".equals(result.reason())||
                            "original_source_record_conflict".equals(result.reason())&&dialogue.identifiedByContext()))
                        units.addAll(dialogueResults(u));
                    else units.add(result);
                    // The native save field explicitly identifies the player. Other names
                    // and original-trainer fields never become player identity.
                    for(var f:u.fields())if(f.role().equals("visible_player_name")&&!f.raw().contains("�"))players.add(f.raw());
                    for(var f:u.fields())if(Set.of("visible_player_name","visible_original_trainer").contains(f.role())) {
                        var name=engine.name(f.raw(),"person",game);int at=u.raw().indexOf(f.raw(),u.raw().indexOf(u.searchText())+u.searchText().length());
                        if(at>=0&&!name.sources().isEmpty()&&!name.value().equals(f.raw())) {
                            var nameUnit=new VisibleUnits.Unit(f.raw(),u.start()+at,u.start()+at+f.raw().length(),f.raw(),null,List.of());
                            units.add(new TranslationEngine.Result(nameUnit,name.value(),name.value(),"original_rsc_name","complete_visible_name_original_lexicon",null,name.sources(),List.of(),name.sources().stream().map(n->n.path("qid").asText()).distinct().toList()));
                        }
                    }
                }
            }
            for(var result:units)for(var b:result.bindings())if(b.sourceSlot().equals("PLAYER")&&b.start()>=0&&b.raw()!=null&&result.bindings().stream().filter(v->Objects.equals(v.raw(),b.raw())).allMatch(v->v.sourceSlot().equals("PLAYER")))players.add(b.raw());
            if(r.typeCandidates().equals(List.of("intro_dialog"))&&r.status().equals("recognized"))observeIntroName(units);
            outputs.add(new RegionResult(String.join("|",r.typeCandidates()),r.rawOcr(),List.copyOf(units)));
        }
        if(players.size()==1)automatic=players.iterator().next();
        cacheKey=key;cached=new Frame(game,List.copyOf(outputs),player(players),manual,automatic,engine.resourceVersion());return cached;
    }

    private void observeIntroName(List<TranslationEngine.Result> units) {
        if(units.stream().flatMap(result->result.sourceQids().stream()).anyMatch(qid->
                qid.equals("rs.script.birch_speech.gBirchSpeech_WhatsYourName")||
                qid.equals("rs.script.birch_speech.gBirchSpeech_Welcome")))confirmedIntroName="";
        for(var result:units)if("original_intro_name_confirmation".equals(result.reason()))
            for(var binding:result.bindings())
                if(binding.sourceSlot().equals("PLAYER")&&binding.start()>=0)confirmedIntroName=binding.raw();
    }

    private static OcrEngine.Region region(List<OcrEngine.Region> regions,String type) {
        return regions.stream().filter(r->r.typeCandidates().equals(List.of(type))).findFirst().orElse(null);
    }

    private List<TranslationEngine.Result> dialogueResults(VisibleUnits.Unit unit) {
        if(dialogue.units().isEmpty()) {
            return List.of(new TranslationEngine.Result(unit,unit.raw(),null,"retained_japanese",dialogue.retainedReason(),null,List.of(),List.of(),dialogue.candidateQids()));
        }
        var results=new ArrayList<TranslationEngine.Result>();
        int at=0;
        for(var translated:dialogue.units()) {
            retainDialogueGap(results,unit.raw(),at,translated.unit().start());
            results.add(translated);at=translated.unit().end();
        }
        retainDialogueGap(results,unit.raw(),at,unit.raw().length());
        return results;
    }

    private void retainDialogueGap(List<TranslationEngine.Result> units,String raw,int start,int end) {
        String text=raw.substring(start,end);
        if(text.isBlank())return;
        var unit=new VisibleUnits.Unit(text,start,end,text,null,List.of());
        String reason=dialogue.retainedReason();
        if("original_dialogue_window_unresolved".equals(reason))reason="incomplete_visible_semantic_unit";
        units.add(new TranslationEngine.Result(unit,text,null,"retained_japanese",reason,null,List.of(),List.of(),dialogue.candidateQids()));
    }

    private void observeMove(List<OcrEngine.Region> regions,BufferedImage image) {
        var list=region(regions,"summary_battle_moves");
        var description=region(regions,"summary_move_description");
        if(image==null||list==null||description==null||!moveList.equals(list.rawOcr())||
                !description.status().equals("pending")&&!moveDescription.equals(description.rawOcr()))selectedMove="";
        moveList=list==null?"":list.rawOcr();
        if(description==null||!description.status().equals("pending"))moveDescription=description==null?"":description.rawOcr();
        if(image==null||list==null||description==null||list.status().equals("pending"))return;
        var boxes=SummaryMoveSelection.outlines(image,new Box(80,24,160,88));
        if(boxes.isEmpty())return;
        selectedMove="";
        if(boxes.size()!=1||boxes.getFirst().y()>=96)return;
        int row=(int)boxes.getFirst().y();
        var name=new StringBuilder();
        for(var glyph:list.characters())if(glyph.y()==row&&glyph.x()>=120&&glyph.x()<176)name.append(glyph.raw());
        if(!TranslationEngine.INVALID.matcher(name).find())selectedMove=name.toString();
    }
}
