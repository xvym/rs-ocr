package io.github.rsocr.desktop.translation;

import com.fasterxml.jackson.databind.JsonNode;
import java.awt.image.BufferedImage;
import java.util.*;
import java.util.regex.Pattern;

/** Matches complete current dialogue windows, with optional observed forward continuity. */
final class DialogueWindows {
    private static final Pattern SLOT = Pattern.compile("\uE000(PLAYER|RIVAL|KUN|ACTOR|AFFECTED_ACTOR|ABILITY)\uE001");
    private static final String CHINESE_CHARACTER = "[\\p{IsHan}，。！？、：；…]";
    private static final Pattern CHINESE_WRAP = Pattern.compile("(?<="+CHINESE_CHARACTER+")\n(?="+CHINESE_CHARACTER+")");
    record Position(String qid, String game, int index) {
        Position previous() { return new Position(qid, game, index - 1); }
    }
    record PageProgress(int page, int firstObservedLine, String lastLine, Map<String,String> earlierValues) {}
    record Observed(List<TranslationEngine.Result> units, Map<Position,PageProgress> positions, List<String> candidateQids,
                    String retainedReason, boolean identifiedByContext,Map<String,String> excludedCandidates,String selection) {
        static final Observed EMPTY = new Observed(List.of(), Map.of(), List.of(), null, false,Map.of(),"no_candidate");
    }
    private record Line(String raw, int start, TranslationEngine.Projection projection) {}
    private record Template(Pattern pattern, List<String> slots, String literal, int identifyingCharacters) {}
    private record Window(Position position, int page, int start, JsonNode source, JsonNode parts, JsonNode equivalentPart,
                          JsonNode earlyPart, JsonNode visibleParts, DialogueScene scene,
                          Set<Position> transitionFrom, List<Template> templates,
                          boolean needsContinuity, boolean waitingForScroll, boolean confirmedPartial, boolean confirmedRetained,
                          boolean previousTail, boolean versionEvidence) {}
    private record WindowKey(String type, List<String> lines) {}
    private record Match(Window window, List<TranslationEngine.Capture> captures) {}
    private record Output(int start, int end, String text) {}

    private final Map<WindowKey, List<Window>> exact = new HashMap<>();
    private final List<Window> templated = new ArrayList<>();

    DialogueWindows(JsonNode sources) {
        var patterns = new HashMap<String, Template>();
        for (var source : sources) {
            String qid = source.path("qid").asText(), game = source.path("game").asText();
            for (var window : source.path("windows")) {
                var keys = new ArrayList<String>();
                var templates = new ArrayList<Template>();
                for (var line : window.path("lines")) {
                    String key = TranslationEngine.project(line.asText(), true).key();
                    keys.add(key);
                    templates.add(patterns.computeIfAbsent(key, DialogueWindows::template));
                }
                var position = new Position(qid, game, window.path("position").asInt());
                var transitions = new HashSet<Position>();
                for (var prior : window.path("transitionFrom"))
                    transitions.add(new Position(prior.path("qid").asText(),game,prior.path("position").asInt()));
                var indexed = new Window(position, window.path("page").asInt(), window.path("start").asInt(), source, window.path("parts"),
                        window.path("equivalentPart"),window.path("earlyPart"),window.path("visibleParts"),
                        DialogueScene.valueOf(window.path("scene").asText("NONE")),Set.copyOf(transitions),templates,
                        !window.path("standalone").asBoolean()&&templates.stream().mapToInt(Template::identifyingCharacters).sum() < 4,
                        window.path("waitingForScroll").asBoolean(),
                        window.path("confirmedPartial").asBoolean(),window.path("confirmedRetained").asBoolean(),
                        window.path("previousTail").asBoolean(),window.path("versionEvidence").asBoolean());
                if(keys.stream().anyMatch(line->line.indexOf('\uE002')>=0))continue;
                if (templates.stream().anyMatch(t -> !t.slots.isEmpty())) templated.add(indexed);
                else exact.computeIfAbsent(new WindowKey(source.path("type").asText(),List.copyOf(keys)), unused -> new ArrayList<>()).add(indexed);
            }
        }
    }

    private static Template template(String key) {
        var matcher = SLOT.matcher(key);
        var regex = new StringBuilder();
        var slots = new ArrayList<String>();
        int start = 0, identifyingCharacters = 0;
        String longest = "";
        while (matcher.find()) {
            String literal = key.substring(start, matcher.start());
            identifyingCharacters += (int)literal.codePoints().filter(Character::isLetterOrDigit).count();
            if (literal.length() > longest.length()) longest = literal;
            regex.append(Pattern.quote(literal));
            String slot = matcher.group(1);
            slots.add(slot);
            regex.append(switch(slot) {
                case "KUN" -> "(くん|ちゃん)";
                case "ACTOR","AFFECTED_ACTOR" -> "(.{1,18})";
                case "ABILITY" -> "(.{1,12})";
                default -> "(.{1,5})";
            });
            start = matcher.end();
        }
        String tail = key.substring(start);
        identifyingCharacters += (int)tail.codePoints().filter(Character::isLetterOrDigit).count();
        if (tail.length() > longest.length()) longest = tail;
        return new Template(slots.isEmpty() ? null : Pattern.compile(regex.append(Pattern.quote(tail)).toString()), slots, longest, identifyingCharacters);
    }

    DialogueScene sceneFor(String raw,String type,BufferedImage image) {
        if(image==null||raw.length()>16||raw.contains("\n"))return DialogueScene.NONE;
        var key=new WindowKey(type,List.of(TranslationEngine.project(raw,true).key()));
        if(exact.getOrDefault(key,List.of()).stream().noneMatch(w->w.scene()!=DialogueScene.NONE))return DialogueScene.NONE;
        return DialogueScene.identify(image);
    }

    Observed observe(String raw, String type, String game, Map<Position,PageProgress> previous,
                     TranslationEngine engine, TranslationSession.Player fallbackPlayer, DialogueScene scene,boolean regionLost) {
        if (raw.isBlank() || TranslationEngine.INVALID.matcher(raw).find()) return Observed.EMPTY;
        var lines = new ArrayList<Line>();
        int offset = 0;
        for (String line : raw.split("\n", -1)) {
            var projection = TranslationEngine.project(line, true);
            if (projection.key().isEmpty()) return Observed.EMPTY;
            lines.add(new Line(line, offset, projection));
            offset += line.length() + 1;
        }
        if (lines.size() > 2) return Observed.EMPTY;
        var keys = lines.stream().map(l -> l.projection.key()).toList();
        var matches = new ArrayList<Match>();
        var excluded=new LinkedHashMap<String,String>();
        for (var window : exact.getOrDefault(new WindowKey(type,keys), List.of())) {
            if (applies(window, game)) matches.add(new Match(window, List.of()));
        }
        for (var window : templated) {
            if (!type.equals(window.source.path("type").asText()) || !applies(window, game) || window.templates.size() != lines.size()) continue;
            var captures = captures(window, lines);
            if(captures!=null) {
                if(!captures.stream().allMatch(c->engine.validDialogueCapture(c,window.position.game))) {
                    excluded.put(window.position.qid,"invalid_slot_value");
                    continue;
                }
                boolean weakNameOnly=window.templates.stream().mapToInt(Template::identifyingCharacters).sum()==0&&
                    captures.stream().anyMatch(c->c.slot().equals("PLAYER")||c.slot().equals("RIVAL"));
                if(!weakNameOnly||!regionLost&&previous.containsKey(window.position.previous())||
                    !Collections.disjoint(previous.keySet(),window.transitionFrom)||
                    (fallbackPlayer!=null&&captures.stream().anyMatch(c->c.slot().equals("PLAYER")&&c.raw().equals(fallbackPlayer.raw()))))
                    matches.add(new Match(window,captures));
                else excluded.put(window.position.qid,"weak_name_without_identity_or_continuity");
            }
        }
        if (matches.isEmpty()) return new Observed(List.of(),Map.of(),List.of(),null,false,Map.copyOf(excluded),"no_candidate");
        String provenGame=uniqueGame(matches);
        if(game.equals("both")&&provenGame!=null&&matches.stream().allMatch(m->m.window.versionEvidence))game=provenGame;

        var sceneMatches=matches.stream().filter(m->scene!=DialogueScene.NONE&&m.window.scene()==scene).toList();
        boolean hasScene=represented(sceneMatches,game);
        var continued = matches.stream().filter(m -> {
            var window=m.window;
            var prior=previous.get(window.position.previous());
            return !regionLost&&prior!=null&&(prior.page!=window.page||window.start==0||prior.lastLine.equals(keys.getFirst()));
        }).toList();
        if(!represented(continued,game)&&previous.keySet().stream().map(Position::qid).distinct().count()==1) {
            // A reviewed script transition must start from an unambiguous observed endpoint.
            var transition=matches.stream().filter(m->!Collections.disjoint(m.window.transitionFrom,previous.keySet())).toList();
            if(!transition.isEmpty())continued=transition;
        }
        String continuedGame=uniqueGame(continued);
        if(game.equals("both")&&continuedGame!=null&&previous.keySet().stream().allMatch(p->p.game.equals(continuedGame))&&
            continued.stream().allMatch(m->previous.containsKey(m.window.position.previous())))game=continuedGame;
        boolean hasContinuity = represented(continued, game);
        var selected = hasScene ? sceneMatches : hasContinuity ? continued : matches;
        var positions = new HashMap<Position,PageProgress>();
        // A punctuation-only or name-only window cannot start a sequence which
        // then lends authority to the next similarly ambiguous window.
        if (hasScene || hasContinuity || selected.stream().allMatch(m -> !m.window.needsContinuity))for(var match:selected) {
            var window=match.window;
            var prior=hasContinuity?previous.get(window.position.previous()):null;
            // Clear-screen pages begin a new span even within the same script.
            int first=prior!=null&&prior.page==window.page?prior.firstObservedLine:window.start;
            var earlier=new HashMap<String,String>();
            if(prior!=null&&prior.page==window.page)earlier.putAll(prior.earlierValues);
            for(var capture:match.captures)if(capture.slot().equals("AFFECTED_ACTOR"))earlier.put(capture.slot(),capture.raw());
            positions.put(window.position,new PageProgress(window.page,first,keys.getLast(),Map.copyOf(earlier)));
        }
        var units = consensus(raw,lines,selected,game,hasContinuity||hasScene,positions,engine,hasScene);
        boolean identifiedByContext=(hasContinuity||hasScene)&&!units.isEmpty()&&
            selected.stream().map(m->m.window.position.qid).distinct().count()==1;
        // A source shared by both versions may still identify this window without history.
        if (units.isEmpty() && hasContinuity&&!hasScene)
            units=consensus(raw,lines,matches,game,false,Map.of(),engine,false);
        // Identical literal openings may share an output without proving which script follows.
        if(units.isEmpty()&&!hasContinuity&&!hasScene&&matches.stream().map(m->m.window.position.qid).distinct().count()>1&&
            matches.stream().allMatch(m->m.captures.isEmpty()&&m.window.scene==DialogueScene.NONE&&
                m.window.templates.stream().mapToInt(Template::identifyingCharacters).sum()>0))
            units=consensus(raw,lines,matches,game,true,Map.of(),engine,false);
        if (units.isEmpty()&&!hasScene) units=equivalentConsensus(raw,lines,selected,game,hasContinuity,positions,engine);
        boolean earlyVerified=hasEarlyProof(matches,game);
        var early=earlyVerified?earlyConsensus(raw,lines,matches,engine,fallbackPlayer):null;
        boolean usedEarly=early!=null&&units.stream().noneMatch(unit->unit.unit().start()<early.unit().end()&&early.unit().start()<unit.unit().end());
        if(usedEarly) {
            var combined=new ArrayList<>(units);
            combined.add(early);
            combined.sort(Comparator.comparingInt(unit->unit.unit().start()));
            units=List.copyOf(combined);
        }
        if(units.isEmpty()&&!hasScene)
            units=consensus(raw,lines,selected,game,hasContinuity,positions,engine,true);
        boolean needsScroll=selected.stream().allMatch(match->{
            var window=match.window;
            var observed=positions.get(window.position);
            int first=observed==null?window.start:observed.firstObservedLine;
            return window.waitingForScroll||requiresEarlierRows(window.parts,first);
        });
        String retainedReason=retainedReason(selected,game,hasContinuity,needsScroll&&!usedEarly);
        if(units.isEmpty()&&earlyVerified&&matches.stream().allMatch(match->match.window.earlyPart.path("manualPlayer").asBoolean()))
            retainedReason="original_dialogue_player_required";
        if(lines.size()==2&&!units.isEmpty()&&units.getFirst().unit().start()==lines.get(1).start&&
                selected.stream().allMatch(match->match.window.previousTail))
            retainedReason="original_dialogue_previous_tail";
        return new Observed(units, Map.copyOf(positions), matches.stream().map(m -> m.window.position.qid).distinct().sorted().toList(),
                retainedReason,identifiedByContext,Map.copyOf(excluded),hasScene?"scene":hasContinuity?"continuity":"current_window");
    }

    private static String retainedReason(List<Match> matches,String game,boolean hasContinuity,boolean needsScroll) {
        if(!represented(matches,game))return "original_dialogue_game_missing";
        if(needsScroll)return "original_dialogue_scroll_context_required";
        if(matches.stream().allMatch(match->match.window.confirmedRetained))return "original_dialogue_reviewed_retention";
        if(matches.stream().allMatch(match->match.window.confirmedPartial))return "original_dialogue_known_partial";
        if(matches.stream().map(match->match.window.position.qid).distinct().limit(2).count()>1)return "original_dialogue_source_ambiguous";
        if(!hasContinuity&&matches.stream().anyMatch(match->match.window.needsContinuity))return "original_dialogue_start_context_required";
        return "original_dialogue_window_unresolved";
    }

    private static boolean requiresEarlierRows(JsonNode parts,int firstObservedLine) {
        for(var part:parts)if(part.has("requiresObservedFrom")&&firstObservedLine>part.path("requiresObservedFrom").asInt())return true;
        return false;
    }

    private static boolean applies(Window window, String game) {
        return game.equals("both") || window.position.game.equals(game);
    }

    private static boolean represented(List<Match> matches, String game) {
        return game.equals("both") ? matches.stream().map(m -> m.window.position.game).distinct().count() == 2 :
            matches.stream().allMatch(m->m.window.position.game.equals(game))&&!matches.isEmpty();
    }
    private static String uniqueGame(List<Match> matches) {
        if(matches.isEmpty())return null;
        String game=matches.getFirst().window.position.game;
        return matches.stream().allMatch(m->m.window.position.game.equals(game))?game:null;
    }

    private static List<TranslationEngine.Capture> captures(Window window, List<Line> lines) {
        var captures = new LinkedHashMap<String, TranslationEngine.Capture>();
        for (int i = 0; i < lines.size(); i++) {
            var template = window.templates.get(i);
            var line = lines.get(i);
            String key = line.projection.key();
            if (template.pattern == null) {
                if (!key.equals(template.literal)) return null;
                continue;
            }
            if (!key.contains(template.literal)) return null;
            var matcher = template.pattern.matcher(key);
            if (!matcher.matches()) return null;
            for (int group = 1; group <= matcher.groupCount(); group++) {
                String slot = template.slots.get(group - 1);
                var offsets = line.projection.offsets();
                int start = offsets.get(matcher.start(group)), end = offsets.get(matcher.end(group) - 1) + 1;
                String raw = line.raw.substring(start, end);
                var prior = captures.putIfAbsent(slot, new TranslationEngine.Capture(slot, raw, line.start + start, line.start + end));
                if (prior != null && !prior.raw().equals(raw)) return null;
            }
        }
        return List.copyOf(captures.values());
    }

    private static List<TranslationEngine.Result> consensus(String raw, List<Line> lines, List<Match> matches, String game,
                                                            boolean hasContinuity, Map<Position,PageProgress> progress,
                                                            TranslationEngine engine, boolean visibleOnly) {
        if (!represented(matches, game)) return List.of();
        var groups = new LinkedHashMap<Output, List<TranslationEngine.Result>>();
        for (var match : matches) {
            var outputs=new HashSet<Output>();
            for (var part : visibleOnly?match.window.visibleParts:match.window.parts) {
                var result=render(raw,lines,match,part,hasContinuity,progress,engine);
                if (result != null) {
                    // Single-line printer wraps can move between original releases.
                    // Match the wording while keeping one original output verbatim.
                    var unit=result.unit();
                    var output=new Output(unit.start(),unit.end(),printedWording(result.chinese()));
                    if(outputs.add(output))groups.computeIfAbsent(output,unused->new ArrayList<>()).add(result);
                }
            }
        }
        // Each emitted unit must be supported by every applicable source, including
        // sources which have an indexed window but no approved quote for that span.
        return groups.values().stream().filter(results -> results.size() == matches.size()).map(DialogueWindows::combineCitations)
                .sorted(Comparator.comparingInt(r -> r.unit().start())).toList();
    }

    private static List<TranslationEngine.Result> equivalentConsensus(String raw,List<Line> lines,List<Match> matches,String game,
            boolean hasContinuity,Map<Position,PageProgress> progress,TranslationEngine engine) {
        if(!represented(matches,game))return List.of();
        String group=matches.getFirst().window.equivalentPart.path("ambiguityReview").asText();
        if(group.isEmpty()||matches.stream().anyMatch(m->!group.equals(m.window.equivalentPart.path("ambiguityReview").asText())))return List.of();
        var results=new ArrayList<TranslationEngine.Result>();
        for(var match:matches.stream().sorted(Comparator.comparingInt(m->m.window.equivalentPart.path("preference").asInt())).toList()) {
            var result=render(raw,lines,match,match.window.equivalentPart,hasContinuity,progress,engine);
            if(result==null)return List.of();
            results.add(result);
        }
        return List.of(combineCitations(results));
    }

    private static boolean hasEarlyProof(List<Match> matches,String game) {
        if(!represented(matches,game))return false;
        // Early publication must agree across the current-frame candidates,
        // including any named template that also matches the observed text.
        String proof=matches.getFirst().window.earlyPart.path("earlyDialogueProof").asText();
        return !proof.isEmpty()&&matches.stream().allMatch(m->proof.equals(m.window.earlyPart.path("earlyDialogueProof").asText()));
    }

    private static TranslationEngine.Result earlyConsensus(String raw,List<Line> lines,List<Match> matches,
            TranslationEngine engine,TranslationSession.Player fallbackPlayer) {
        String wording=matches.getFirst().window.earlyPart.path("earlyWordingReview").asText();
        boolean reviewedWording=!wording.isEmpty()&&matches.stream().allMatch(m->wording.equals(m.window.earlyPart.path("earlyWordingReview").asText()));
        var ordered=reviewedWording?matches.stream().sorted(Comparator.comparingInt(m->m.window.earlyPart.path("preference").asInt())).toList():matches;
        var results=new ArrayList<TranslationEngine.Result>();
        for(var match:ordered) {
            var part=match.window.earlyPart;
            var result=render(raw,lines,match,part,false,Map.of(),engine,fallbackPlayer);
            if(result==null&&part.has("withoutPlayer"))
                result=render(raw,lines,match,part.get("withoutPlayer"),false,Map.of(),engine);
            if(result==null)return null;
            results.add(result);
        }
        if(!reviewedWording&&results.stream().map(result->printedWording(result.chinese())).distinct().count()!=1)return null;
        return combineCitations(results);
    }

    private static TranslationEngine.Result render(String raw,List<Line> lines,Match match,JsonNode part,boolean hasContinuity,
            Map<Position,PageProgress> progress,TranslationEngine engine) {
        return render(raw,lines,match,part,hasContinuity,progress,engine,null);
    }

    private static TranslationEngine.Result render(String raw,List<Line> lines,Match match,JsonNode part,boolean hasContinuity,
            Map<Position,PageProgress> progress,TranslationEngine engine,TranslationSession.Player fallbackPlayer) {
        var window=match.window;
        if(window.needsContinuity&&!hasContinuity)return null;
        var observed=progress.get(window.position);
        int firstObserved=observed==null?window.start:observed.firstObservedLine;
        if(part.has("requiresObservedFrom")&&firstObserved>part.path("requiresObservedFrom").asInt())return null;
        var first=lines.get(part.path("from").asInt());
        var last=lines.get(part.path("to").asInt()-1);
        return engine.dialoguePart(raw,first.start,last.start+last.raw.length(),window.source,part,match.captures,fallbackPlayer,
            observed==null?Map.of():observed.earlierValues);
    }

    private static TranslationEngine.Result combineCitations(List<TranslationEngine.Result> results) {
        var first=results.getFirst();
        var citations=results.stream().flatMap(r->r.citations().stream()).distinct().toList();
        var sourceQids=results.stream().flatMap(r->r.sourceQids().stream()).distinct().toList();
        return new TranslationEngine.Result(first.unit(),first.output(),first.chinese(),first.status(),first.reason(),null,citations,first.bindings(),sourceQids);
    }

    static String printedWording(String chinese) {
        return CHINESE_WRAP.matcher(chinese).replaceAll("");
    }
}
