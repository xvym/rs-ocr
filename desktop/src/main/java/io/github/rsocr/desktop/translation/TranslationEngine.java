package io.github.rsocr.desktop.translation;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import java.util.regex.*;
import static io.github.rsocr.desktop.translation.VisibleUnits.*;

/** Offline interpreter of source-linked S6 rules. No generated Chinese or semantic veto. */
public final class TranslationEngine {
    public static final String POLICY="rsc-original-only-v1";
    public record Binding(String token,String sourceSlot,String raw,String value,int start,int end,String identitySource,List<JsonNode> citations) {}
    public record Result(Unit unit,String output,String chinese,String status,String reason,String ruleId,List<JsonNode> citations,List<Binding> bindings,List<String> sourceQids) {
        public boolean translated() {return chinese!=null;}
    }
    public record Name(String raw,String value,List<JsonNode> sources) {}
    record Projection(String key,List<Integer> offsets) {}
    record Capture(String slot,String raw,int start,int end) {}
    private record Hit(String qid,int page,int lineStart,int lineCount,List<Capture> captures,JsonNode meaning,JsonNode model) {}
    private record Bound(String output,List<JsonNode> citations,List<Binding> bindings,String family) {}
    private static final class MatchingLimit extends RuntimeException {}
    private final JsonNode data,visible,variables;
    private final Map<String,JsonNode> rules=new HashMap<>();
    private final Map<String,List<JsonNode>> lexical=new HashMap<>(),lexicalDisplay=new HashMap<>(),lexicalHomoglyphs=new HashMap<>(),plans=new HashMap<>(),contracts=new HashMap<>();
    private final Set<String> included=new HashSet<>();
    private final Map<String,Set<String>> additionalLexicalWindows=new HashMap<>();
    private final Map<String,List<JsonNode>> sourceRecords=new HashMap<>();
    private final Map<String,List<JsonNode>> sourceTemplates=new HashMap<>();
    private final Map<String,List<JsonNode>> speciesPairTemplates=new HashMap<>();
    final DialogueWindows dialogueWindows;
    private final Map<String,JsonNode> originalCandidates=new HashMap<>();
    private final String allowed,resourceVersion;
    private static final Pattern TOKEN=Pattern.compile("\\[[^\\]]+\\]|\\\\v\\\\h[0-9A-Fa-f]{2}");
    static final Pattern INVALID=Pattern.compile("[\\[\\]{}\\\\�\\uE000\\uE001\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F]");

    public TranslationEngine(ObjectMapper mapper) throws IOException {
        byte[] bytes;
        try(var stream=TranslationEngine.class.getResourceAsStream("/translation/runtime.json")) {if(stream==null)throw new IOException("缺少原汉化资源，请重新构建桌面程序");bytes=stream.readAllBytes();}
        JsonNode manifest;
        try(var stream=TranslationEngine.class.getResourceAsStream("/translation/manifest.json")) {if(stream==null)throw new IOException("缺少中文资源清单");manifest=mapper.readTree(stream);}
        resourceVersion=digest(bytes);
        if(!resourceVersion.equals(manifest.path("sha256").asText()))throw new IOException("原汉化资源校验失败");
        data=mapper.readTree(bytes);visible=data.path("visible");variables=visible.path("variableBindings");
        if(!POLICY.equals(data.path("translationPolicy").asText())||!data.path("sourceSelection").asText().equals("unique_original_rsc_text")||data.path("semanticDifferenceFallback").asBoolean(true))throw new IOException("原汉化资源政策不兼容");
        for(var s:data.path("rscSources"))if(!s.path("repository").asText().equals("UWorldGX/pkmn_rs_chn_rsc")||!s.path("commit").asText().equals("f513cf437acca23d1a5882650ee3b148dc463a17"))throw new IOException("汉化来源版本不兼容");
        for(var entries=data.path("additionalLexicalWindows").fields();entries.hasNext();) {
            var entry=entries.next();var kinds=new HashSet<String>();for(var kind:entry.getValue())kinds.add(kind.asText());
            additionalLexicalWindows.put(entry.getKey(),Set.copyOf(kinds));
        }
        for(var r:visible.path("rules"))rules.put(ruleKey(r.path("type").asText(),r.path("searchText").asText(),nullable(r.get("kind"))),r);
        for(var group:List.of("lexicon","units"))for(var r:data.path(group)) {
            String key=project(r.path("japanese").asText(),false).key;
            String displayKey=project(r.path("japanese").asText(),true).key;
            lexical.computeIfAbsent(key,k->new ArrayList<>()).add(r);
            lexicalDisplay.computeIfAbsent(displayKey,k->new ArrayList<>()).add(r);
            lexicalHomoglyphs.computeIfAbsent(kanaHomoglyphKey(displayKey),k->new ArrayList<>()).add(r);
        }
        for(var group:List.of("sourceRecords","desktopRecords"))for(var r:data.path(group)) {
            if(r.path("mode").asText().equals("named_template")) {
                for(var type:r.path("types")) {
                    sourceTemplates.computeIfAbsent(type.asText(),unused->new ArrayList<>()).add(r);
                    if(r.path("context").path("distinctSpeciesPair").asBoolean())
                        speciesPairTemplates.computeIfAbsent(type.asText(),unused->new ArrayList<>()).add(r);
                }
            } else sourceRecords.computeIfAbsent(project(r.path("matchText").asText(),true).key,k->new ArrayList<>()).add(r);
        }
        for(var p:visible.path("semanticUnits").path("plans"))for(var a:p.path("anchors"))plans.computeIfAbsent(ruleKey(p.path("type").asText(),project(a.path("japanese").asText(),true).key,nullable(p.get("kind"))),k->new ArrayList<>()).add(p);
        for(var c:variables.path("contracts"))contracts.computeIfAbsent(c.path("type").asText(),k->new ArrayList<>()).add(c);
        for(var t:data.path("includedTypes"))included.add(t.asText());
        for(var c:data.path("candidates"))originalCandidates.put(c.path("id").asText(),c);
        allowed=variables.path("battleTemplates").path("actor").path("allowedCharacters").asText()+" 　";
        dialogueWindows=new DialogueWindows(data.path("dialogueWindows"));
    }
    public String resourceVersion() {return resourceVersion;}
    /** Read-only clues for a failed lookup; these never select or publish Chinese. */
    List<String> diagnosticHints(Result result,String type,String game) {
        if(result.translated())return List.of();
        var hints=new LinkedHashSet<String>();var unit=result.unit();
        var rows=lexical.getOrDefault(project(unit.searchText(),false).key,List.of());
        var sameKind=rows.stream().filter(r->unit.kind()==null||unit.kind().equals(r.path("kind").asText())).toList();
        if(!sameKind.isEmpty()&&sameKind.stream().noneMatch(r->applicable(r,game)))
            hints.add("词库有相同日文，但属于其他游戏版本；请核对上方的游戏选择。");
        if(!rows.isEmpty()&&sameKind.isEmpty())hints.add("词库有相同日文，但类别不同："+String.join("、",rows.stream().map(r->r.path("kind").asText()).distinct().sorted().toList())+"。请先核对识别到的窗口和字段类别。");
        for(var rule:visible.path("rules")) {
            if(!project(rule.path("searchText").asText(),false).key.equals(project(unit.searchText(),false).key))continue;
            if(!rule.path("type").asText().equals(type))hints.add("相同日文在其他窗口有登记规则："+rule.path("type").asText()+"。这不代表该规则可直接用于当前窗口。");
            else if(Objects.equals(nullable(rule.get("kind")),unit.kind())&&!rule.path("searchText").asText().equals(unit.searchText()))
                hints.add("当前窗口存在仅空白或换行不同的登记文本；窗口规则使用原始查找文本精确匹配，需检查排版差异。");
            if(hints.size()>=4)break;
        }
        return List.copyOf(hints);
    }
    private static String digest(byte[] b) {try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b));}catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}}
    private static String nullable(JsonNode n) {return n==null||n.isNull()?null:n.asText();}
    private static String ruleKey(String type,String text,String kind) {return type+"\u0000"+Objects.toString(kind,"")+"\u0000"+text;}
    private static boolean applicable(JsonNode n,String game) {return game.equals("both")||n.path("game").asText().equals("both")||n.path("game").asText().equals(game);}
    private static List<String> games(String game) {if(!Set.of("ruby","sapphire","both").contains(game))throw new IllegalArgumentException("未知游戏版本");return game.equals("both")?List.of("ruby","sapphire"):List.of(game);}
    private static boolean space(char c) {return c==' '||c=='　'||c=='\t'||c=='\r'||c=='\n';}
    private static boolean digit(char c) {return c>='0'&&c<='9'||c>='０'&&c<='９';}
    static Projection project(String raw,boolean display) {
        var key=new StringBuilder();var offsets=new ArrayList<Integer>();
        for(int i=0;i<raw.length();i++) {
            char c=raw.charAt(i);
            if(space(c)){int end=i+1;while(end<raw.length()&&space(raw.charAt(end)))end++;if(i>0&&end<raw.length()&&digit(raw.charAt(i-1))&&digit(raw.charAt(end))){key.append(' ');offsets.add(i);}i=end-1;}
            else {key.append(display&&(c>='０'&&c<='９'||c=='Ｈ'||c=='Ｐ')?(char)(c-0xFEE0):display&&c=='／'?'/':c);offsets.add(i);}
        }
        return new Projection(key.toString(),offsets);
    }
    private static String display(String s) {return s.replace("\\p","\n\n").replace("\\n","\n").replace("\\l","\n");}
    private static List<JsonNode> nodes(JsonNode n) {var out=new ArrayList<JsonNode>();if(n!=null)for(var v:n)out.add(v);return out;}
    private static List<JsonNode> citations(JsonNode n,String game) {return nodes(n.path("citations")).stream().filter(c->applicable(c,game)).toList();}
    private static String unique(Collection<String> values) {var set=new LinkedHashSet<>(values);return set.size()==1?set.iterator().next():null;}
    private static List<String> qids(List<JsonNode> cs) {return cs.stream().map(c->c.path("qid").asText()).filter(s->!s.isEmpty()).distinct().toList();}
    private Result fallback(Unit u,String reason,String id) {return new Result(u,u.raw(),null,"retained_japanese",reason,id,List.of(),List.of(),List.of());}
    // The game's へ/ヘ glyphs can be identical. Fold lookup keys only, never OCR or source text.
    private static String kanaHomoglyphKey(String key) {return key.replace('へ','ヘ');}
    private List<JsonNode> lexicalRows(String raw,String kind,String game,boolean typedOnly) {
        String key=project(raw,false).key;
        var exact=selectLexicalRows(lexical.getOrDefault(key,List.of()),kind,game,typedOnly);
        // An exact match, including a conflict, takes precedence over compatible spellings.
        if(!exact.isEmpty())return exact;
        String displayKey=project(raw,true).key;
        var matchingWidth=selectLexicalRows(lexicalDisplay.getOrDefault(displayKey,List.of()),kind,game,typedOnly);
        return matchingWidth.isEmpty()?selectLexicalRows(lexicalHomoglyphs.getOrDefault(kanaHomoglyphKey(displayKey),List.of()),kind,game,typedOnly):matchingWidth;
    }
    private static List<JsonNode> selectLexicalRows(List<JsonNode> candidates,String kind,String game,boolean typedOnly) {
        var rows=candidates.stream().filter(r->applicable(r,game)).toList();
        if(kind!=null){var typed=rows.stream().filter(r->kind.equals(r.path("kind").asText())).toList();if(typedOnly||!typed.isEmpty())return typed;}
        return rows.stream().filter(r->!Set.of("trainer_name","pokeblock","contest_stat","location","easy_chat","contest_category","decoration")
            .contains(r.path("kind").asText())).toList();
    }
    private List<JsonNode> lexicalEvidence(List<JsonNode> rows) {
        var evidence=new ArrayList<JsonNode>();for(var row:rows)for(var id:row.path("candidateIds")){var source=originalCandidates.get(id.asText());if(source!=null)evidence.add(source);}return List.copyOf(evidence);
    }
    private Result output(Unit u,String chinese,String status,String reason,String id,List<JsonNode> cs,List<Binding> bs,boolean whole) {
        int at=u.raw().indexOf(u.searchText());String out=whole?chinese:u.raw().substring(0,at)+chinese+u.raw().substring(at+u.searchText().length());
        return new Result(u,out,chinese,status,reason,id,List.copyOf(cs),List.copyOf(bs),qids(cs));
    }
    boolean validDialogueCapture(Capture capture,String game) {
        if(capture.slot().equals("KUN"))return Set.of("くん","ちゃん").contains(capture.raw());
        if(capture.slot().equals("ABILITY"))return !lexicalRows(capture.raw(),"ability",game,true).isEmpty();
        String text=capture.raw();
        int max=capture.slot().endsWith("ACTOR")?18:5;
        return text.codePointCount(0,text.length())>=1&&text.codePointCount(0,text.length())<=max&&
            text.chars().allMatch(ch->allowed.indexOf(ch)>=0&&"『』「」！？…‥".indexOf(ch)<0);
    }
    Result dialoguePart(String raw,int start,int end,JsonNode source,JsonNode part,List<Capture> captures,
            TranslationSession.Player fallbackPlayer,Map<String,String> earlierValues) {
        var preferred=part.path("preferredWording");
        String game=source.path("game").asText(),quote=preferred.path("output").asText(part.path("output").asText()),qid=source.path("qid").asText();
        var hit=new Hit(qid,0,0,0,captures,JsonNodeFactory.instance.objectNode(),source);
        var bindings=new LinkedHashMap<String,Binding>();
        var tokens=TOKEN.matcher(quote);
        while(tokens.find()) {
            String token=tokens.group(),slot=source.path("bindings").path(token).asText();
            var spec=JsonNodeFactory.instance.objectNode().put("from","capture").put("slot",slot).put("category",slot.equals("KUN")?"honorific":"player");
            boolean battleSlot=slot.endsWith("ACTOR")||slot.equals("ABILITY");
            var binding=battleSlot?dynamicBinding(token,slot,hit,raw,game,true):value(token,spec,hit,raw,game,true);
            if(binding!=null) {
                if(binding.start()<start||binding.end()>end)return null;
                binding=new Binding(binding.token(),binding.sourceSlot(),binding.raw(),binding.value(),
                    binding.start()-start,binding.end()-start,binding.identitySource(),binding.citations());
            } else if(battleSlot&&nodes(part.path("earlierSlots")).stream().anyMatch(s->s.asText().equals(slot))&&
                    earlierValues.containsKey(slot)&&captures.stream().noneMatch(c->c.slot().equals(slot))) {
                String earlier=earlierValues.get(slot);
                var prior=new Hit(qid,0,0,0,List.of(new Capture(slot,earlier,0,earlier.length())),hit.meaning(),source);
                var value=dynamicBinding(token,slot,prior,earlier,game,true);
                if(value!=null)binding=new Binding(token,slot,earlier,value.value(),-1,-1,"observed_earlier_dialogue_row",value.citations());
            } else if(part.path("manualPlayer").asBoolean()&&fallbackPlayer!=null&&
                (fallbackPlayer.source().equals("manual")||part.path("sessionPlayer").asBoolean())&&
                captures.stream().noneMatch(c->c.slot().equals(slot))) {
                binding=bindDialoguePlayer(token,slot,fallbackPlayer,game);
            }
            if(binding==null)return null;
            bindings.put(token,binding);
        }
        String chinese=render(quote,bindings);
        if(chinese==null)return null;
        var citations=new ArrayList<>(lexicalEvidence(List.of(source)).stream().map(candidate-> {
            var citation=((ObjectNode)candidate).deepCopy();
            citation.put("quote",part.path("quote").asText());
            citation.putArray("span").add(part.path("start").asInt()).add(part.path("end").asInt());
            if(part.has("witnesses"))citation.set("alignmentWitnesses",part.get("witnesses"));
            if(part.has("ambiguityReview"))citation.set("ambiguityReview",part.get("ambiguityReview"));
            if(part.has("earlyDialogueProof"))citation.set("earlyDialogueProof",part.get("earlyDialogueProof"));
            if(part.has("earlyWordingReview"))citation.set("earlyWordingReview",part.get("earlyWordingReview"));
            if(part.has("scene"))citation.set("observedScene",part.get("scene"));
            if(source.has("usage"))citation.set("observedUsage",source.get("usage"));
            return (JsonNode)citation;
        }).toList());
        for(var candidate:lexicalEvidence(List.of(preferred))) {
            var citation=((ObjectNode)candidate).deepCopy();
            citation.set("quote",preferred.get("quote"));
            citation.putArray("span").add(preferred.path("start").asInt()).add(preferred.path("end").asInt());
            citations.add(citation);
        }
        source.path("termSources").fields().forEachRemaining(entry->{
            if(part.path("quote").asText().contains("["+entry.getKey()+"]")) {
                var term=originalCandidates.get(entry.getValue().asText());
                if(term==null)throw new IllegalStateException("Missing dialogue placeholder source");
                citations.add(term);
            }
        });
        for(var witness:part.path("earlyWitnesses")) {
            var candidate=originalCandidates.get(witness.path("id").asText());
            if(candidate==null)continue;
            var citation=((ObjectNode)candidate).deepCopy();
            citation.set("quote",witness.get("quote"));
            citation.putArray("span").add(witness.path("start").asInt()).add(witness.path("end").asInt());
            citation.set("earlyDialogueProof",part.get("earlyDialogueProof"));
            citations.add(citation);
        }
        String visible=raw.substring(start,end);
        return output(new Unit(visible,start,end,visible,null,List.of()),chinese,"original_rsc_dialogue_window",part.path("evidence").asText(),null,citations,new ArrayList<>(bindings.values()),true);
    }
    private Binding bindDialoguePlayer(String token,String slot,TranslationSession.Player player,String game) {
        String raw=player.raw();
        if(raw.isEmpty()||raw.chars().anyMatch(ch->allowed.indexOf(ch)<0))return null;
        if(slot.equals("KUN"))return new Binding(token,slot,null,"",-1,-1,"localized_address_suffix",List.of());
        if(!slot.equals("PLAYER"))return null;
        var selected=name(raw,null,game);
        return new Binding(token,slot,raw,selected.value(),-1,-1,player.source(),selected.sources());
    }
    public Name name(String raw,String kind,String game) {
        if(raw==null||raw.isEmpty()||INVALID.matcher(raw).find())return new Name(raw,raw,List.of());
        var rows=lexicalRows(raw,kind,game,false);
        String value=unique(rows.stream().map(r->r.path("chinese").asText()).filter(s->!s.matches(".*[\\\\\\[\\]{}].*")).toList());
        return value==null?new Name(raw,raw,List.of()):new Name(raw,value,lexicalEvidence(rows));
    }
    private Name actorName(String raw,String game) {
        var full=name(raw,null,game);if(!full.sources.isEmpty())return full;
        var projection=project(raw,true);
        for(var p:variables.path("battleTemplates").path("actor").path("prefixes")){
            String prefix=p.path("text").asText(),key=project(prefix,true).key;
            if(projection.key.startsWith(key)&&projection.key.length()>key.length()){
                var localized=originalLiteral(prefix,game,Set.of(p.path("sourceQid").asText()));
                if(localized==null)return full;
                int at=projection.offsets.get(key.length());
                var n=name(raw.substring(at),"species",game);
                var sources=new ArrayList<>(localized.sources);sources.addAll(n.sources);
                return new Name(raw,localized.value+n.value,List.copyOf(sources));
            }
        }
        return full;
    }
    private Name originalLiteral(String raw,String game,Set<String> qids) {
        var rows=sourceRecords.getOrDefault(project(raw,true).key,List.of()).stream()
            .filter(row->applicable(row,game)&&qids.contains(row.path("qid").asText())&&row.path("mode").asText().equals("whole_static_record")).toList();
        if(!games(game).stream().allMatch(g->rows.stream().anyMatch(row->applicable(row,g))))return null;
        String value=unique(rows.stream().map(row->row.path("outputText").asText()).toList());
        return value==null?null:new Name(raw,value,lexicalEvidence(rows));
    }
    public Result lookup(Unit u,String type,String game) {return lookup(u,type,game,true);}
    public Result lookup(Unit u,String type,String game,boolean translateNames) {
        games(game);boolean lexicalOnly=!included.contains(type);
        if(lexicalOnly && !additionalLexicalWindows.containsKey(type))return fallback(u,"outside_first_edition",null);
        if(lexicalOnly && (u.kind()==null || !additionalLexicalWindows.get(type).contains(u.kind())))return fallback(u,"no_reviewed_visible_window",null);
        if(u.searchText().isEmpty()||!u.raw().contains(u.searchText())||INVALID.matcher(u.raw()).find())return fallback(u,"invalid_or_unknown_input",null);
        if(lexicalOnly){var lexical=lexicalResult(u,game);return lexical.translated()?lexical:sourceRecord(u,type,game,translateNames);}
        var rule=rules.get(ruleKey(type,u.searchText(),u.kind()));
        // The frozen scope stays historical. Only types that reach this
        // branch have full lookup enabled in the current desktop package.
        if(rule!=null&&rule.path("disposition").asText().equals("outside_first_edition"))rule=null;
        String id=rule==null?null:rule.path("id").asText();
        var nativeResult=nativeField(u,type,game);if(nativeResult!=null)return nativeResult;
        var meanings=new LinkedHashSet<JsonNode>();
        for(String text:List.of(u.raw(),u.searchText()))for(var p:plans.getOrDefault(ruleKey(type,project(text,true).key,u.kind()),List.of()))
            if(project(p.path("outputMode").asText().equals("whole_unit")?u.raw():u.searchText(),true).key.equals(project(text,true).key))meanings.add(p);
        if(!meanings.isEmpty()) {
            var quotes=new ArrayList<String>();var cs=new ArrayList<JsonNode>();JsonNode first=null;
            for(var p:meanings){var chosen=citations(p,game);if(!games(game).stream().allMatch(g->chosen.stream().anyMatch(c->c.path("game").asText().equals(g))))continue;for(var c:chosen)quotes.add(display(c.path("quote").asText()));cs.addAll(chosen);if(first==null)first=p;}
            String chinese=unique(quotes);if(chinese==null)return fallback(u,"original_semantic_output_conflict",id);
            if(rule!=null&&rule.path("disposition").asText().equals("original_rsc_semantic")&&!rule.path("semanticUnit").asText().equals(first.path("id").asText()))return fallback(u,"semantic_unit_source_conflict",id);
            return output(u,chinese,"original_rsc_semantic_unit","reviewed_original_semantic_unit",id,cs,List.of(),first.path("outputMode").asText().equals("whole_unit"));
        }
        if(rule==null||rule.path("disposition").asText().equals("original_rsc_template")) {
            if(rule==null&&speciesPairTemplates.containsKey(type)) {
                var pair=sourceRecord(u,type,game,translateNames,true);
                if(pair.translated())return pair;
            }
            Bound bound;try{bound=bind(u.searchText(),type,game,translateNames);}catch(MatchingLimit incomplete){return fallback(u,"binding_search_incomplete",id);}
            if(bound!=null&&(rule==null||rule.path("variableFamily").asText().equals(bound.family)))return output(u,bound.output,"original_rsc_bound_template","reviewed_original_template_binding",id,bound.citations,bound.bindings,false);
            if(rule!=null)return fallback(u,"current_variable_binding_not_verified",id);
            // Complete source-backed lexical values may appear beyond the fixed fixtures.
            var lexical=lexicalResult(u,game);
            if(lexical.translated())return lexical;
            var original=sourceRecord(u,type,game,translateNames);
            return original.translated()||lexical.citations().isEmpty()?original:lexical;
        }
        if(!rule.path("disposition").asText().equals("original_rsc_span"))return fallback(u,rule.path("reasonCode").asText(),id);
        var cs=citations(rule,game);String chinese=unique(cs.stream().map(c->display(c.path("quote").asText())).toList());
        if(chinese==null||!games(game).stream().allMatch(g->cs.stream().anyMatch(c->c.path("game").asText().equals(g))))return fallback(u,"original_game_or_wording_conflict",id);
        return output(u,chinese,"original_rsc_visible_span",rule.path("reasonCode").asText(),id,cs,List.of(),false);
    }
    private Result lexicalResult(Unit u,String game) {
        var rows=lexicalRows(u.searchText(),u.kind(),game,true);
        String chinese=unique(rows.stream().map(r->r.path("chinese").asText()).filter(s->!s.matches(".*[\\\\\\[\\]{}].*")).toList());
        if(chinese!=null)return output(u,display(chinese),"original_rsc_available","unique_original_rsc_source",null,lexicalEvidence(rows),List.of(),false);
        if(!rows.isEmpty()){var cs=lexicalEvidence(rows);return new Result(u,u.raw(),null,"retained_japanese","original_rsc_context_required",null,cs,List.of(),qids(cs));}
        return fallback(u,"no_reviewed_visible_window",null);
    }
    private static boolean sourceApplies(JsonNode row,Unit unit,String type,String game) {
        return applicable(row,game)&&(unit.kind()==null||unit.kind().equals(row.path("kind").asText()))
            &&nodes(row.path("types")).stream().anyMatch(t->t.asText().equals(type))
            &&(!row.has("matchLines")||unit.searchText().lines().map(line->project(line,true).key).toList()
                .equals(nodes(row.path("matchLines")).stream().map(JsonNode::asText).toList()));
    }
    private Result sourceRecord(Unit u,String type,String game,boolean translateNames) {
        return sourceRecord(u,type,game,translateNames,false);
    }
    private Result sourceRecord(Unit u,String type,String game,boolean translateNames,boolean speciesPairOnly) {
        var projection=project(u.searchText(),true);
        var rows=speciesPairOnly?List.<JsonNode>of():sourceRecords.getOrDefault(projection.key,List.of()).stream()
            .filter(r->sourceApplies(r,u,type,game)).toList();
        // A damaged neighbouring name must not block a unique description.
        // Use the current name only when it resolves different original outputs.
        if(!rows.isEmpty()&&unique(rows.stream().map(r->r.path("outputText").asText()).toList())==null&&rows.stream().allMatch(r->r.path("context").has("abilityName"))) {
            var names=u.fields().stream().filter(f->f.role().equals("visible_ability")).map(Field::raw).toList();
            var contextual=rows.stream().filter(r->names.stream().anyMatch(n->project(n,false).key.equals(project(r.path("context").path("abilityName").asText(),false).key))).toList();
            if(!contextual.isEmpty())rows=contextual;
        }
        if(type.equals("summary_move_description")&&unique(rows.stream().map(r->r.path("outputText").asText()).toList())==null) {
            var visibleMove=u.fields().stream().filter(f->f.role().equals("visible_move")).map(Field::raw).findFirst().orElse("");
            var qid=unique(lexicalRows(visibleMove,"move",game,true).stream().map(r->r.path("qid").asText()).toList());
            if(qid!=null) {
                var selected=rows.stream().filter(r->r.path("context").path("moveQid").asText().equals(qid)).toList();
                if(games(game).stream().allMatch(g->selected.stream().anyMatch(r->r.path("game").asText().equals(g))))rows=selected;
            }
        }
        var outputs=new ArrayList<String>();var sources=new ArrayList<JsonNode>();var bindings=new ArrayList<Binding>();var represented=new HashSet<String>();
        for(var row:rows){outputs.add(row.path("outputText").asText());sources.addAll(lexicalEvidence(List.of(row)));represented.add(row.path("game").asText());}
        boolean matchedTemplate=false;
        var acquisitionFailures=new LinkedHashMap<String,List<JsonNode>>();
        var templates=(speciesPairOnly?speciesPairTemplates:sourceTemplates).getOrDefault(type,List.of());
        if(rows.isEmpty()&&u.searchText().length()<=512)for(var row:templates) {
            if(!sourceApplies(row,u,type,game)||row.path("fixed").asDouble()/Math.max(1,projection.key.length())<.25)continue;
            var context=row.path("context");
            int acquisitionLines=context.path("acquisitionLineCount").asInt(),dynamicLines=context.path("dynamicLineCount").asInt();
            if((acquisitionLines>0||dynamicLines>0)&&u.searchText().lines().count()!=Math.max(acquisitionLines,dynamicLines))continue;
            if(nodes(row.path("tokens")).stream().filter(t->t.has("literal")).anyMatch(t->!projection.key.contains(t.path("literal").asText())))continue;
            var hits=new ArrayList<Hit>();var work=new int[2];
            enumerate(row,row.path("tokens"),0,0,projection,u.searchText(),new ArrayList<>(),new HashMap<>(),hits,work,false,row.path("qid").asText(),0);
            if(work[0]>4096)return fallback(u,"binding_search_incomplete",null);
            for(var hit:hits) {
                if(acquisitionLines>0&&hit.captures().stream().anyMatch(c->c.slot().equals("POCKET"))&&
                        !acquisitionPocketStartsRow(hit,u.searchText()))continue;
                var firstCaptures=new LinkedHashMap<String,Capture>();for(var capture:hit.captures())firstCaptures.putIfAbsent(capture.slot(),capture);
                var bindingHit=new Hit(hit.qid(),hit.page(),hit.lineStart(),hit.lineCount(),new ArrayList<>(firstCaptures.values()),hit.meaning(),hit.model());
                if(nodes(context.path("unrenderedSlots")).stream().anyMatch(slot->
                    dynamicBinding("",slot.asText(),bindingHit,u.searchText(),row.path("game").asText(),translateNames)==null))continue;
                var values=new LinkedHashMap<String,Binding>();boolean valid=true;
                for(var it=row.path("bindings").fields();it.hasNext();) {
                    var e=it.next();String slot=e.getValue().asText();var spec=JsonNodeFactory.instance.objectNode().put("from","capture").put("slot",slot).put("category",slot.equals("KUN")?"honorific":slot.startsWith("B_")?"actor":"player");
                    String sourceGame=row.path("game").asText();
                    var bound=dynamicLines>0?dynamicBinding(e.getKey(),slot,bindingHit,u.searchText(),sourceGame,translateNames):slot.equals("ITEM")||slot.equals("POCKET")
                        ?acquisitionBinding(e.getKey(),slot,bindingHit,sourceGame)
                        :value(e.getKey(),spec,bindingHit,u.searchText(),sourceGame,translateNames);
                    if(bound==null) {
                        if(acquisitionLines>0) {
                            String reason=switch(slot) {
                                case "ITEM" -> "item_name_not_in_lexicon";
                                case "POCKET" -> "item_pocket_not_in_lexicon";
                                default -> "acquisition_player_not_verified";
                            };
                            acquisitionFailures.computeIfAbsent(reason,unused->new ArrayList<>()).addAll(lexicalEvidence(List.of(row)));
                        }
                        valid=false;break;
                    }
                    values.put(e.getKey(),bound);
                }
                if(!valid)continue;
                if(speciesPairOnly&&values.values().stream().filter(value->value.sourceSlot().endsWith("POKEMON")&&
                    !typedName(value.raw(),"species",row.path("game").asText()).sources().isEmpty()).count()!=2)continue;
                String text=render(row.path("outputText").asText(),values);if(text==null)continue;
                matchedTemplate=true;outputs.add(text);bindings.addAll(values.values());sources.addAll(lexicalEvidence(List.of(row)));represented.add(row.path("game").asText());
            }
        }
        if(!acquisitionFailures.isEmpty()&&!represented.containsAll(games(game))) {
            var failureSources=acquisitionFailures.values().stream().flatMap(List::stream).distinct().toList();
            var reason=acquisitionFailures.size()==1?acquisitionFailures.keySet().iterator().next():"acquisition_binding_not_verified";
            return new Result(u,u.raw(),null,"retained_japanese",reason,null,failureSources,List.of(),qids(failureSources));
        }
        if(outputs.isEmpty())return fallback(u,"no_reviewed_visible_window",null);
        String chinese=unique(outputs);
        if(chinese==null&&represented.containsAll(games(game))&&
                unique(outputs.stream().map(String::strip).toList())!=null)
            return output(u,outputs.getFirst().strip(),matchedTemplate?"original_rsc_source_template":"original_rsc_source_record",
                "original_source_print_padding",null,sources,bindings,false);
        if(chinese==null&&type.equals("field_dialog")&&!rows.isEmpty()&&represented.containsAll(games(game))&&
                unique(outputs.stream().map(DialogueWindows::printedWording).toList())!=null)
            return output(u,outputs.getFirst(),"original_rsc_dialogue_window","original_dialogue_print_wrap",null,sources,bindings,false);
        if(chinese==null)return new Result(u,u.raw(),null,"retained_japanese","original_source_record_conflict",null,List.copyOf(sources),List.of(),qids(sources));
        if(!represented.containsAll(games(game)))return fallback(u,"original_source_game_missing",null);
        return output(u,chinese,matchedTemplate?"original_rsc_source_template":"original_rsc_source_record","complete_original_source_record",null,sources,bindings,false);
    }
    private static boolean acquisitionPocketStartsRow(Hit hit,String raw) {
        return hit.captures().stream().filter(c->c.slot().equals("POCKET")).anyMatch(c->{
            int newline=raw.indexOf('\n');
            return c.start()>newline&&raw.substring(newline+1,c.start()).isBlank();
        });
    }
    private Binding acquisitionBinding(String token,String slot,Hit hit,String game) {
        var captured=hit.captures().stream().filter(c->c.slot().equals(slot)).findFirst().orElse(null);
        if(captured==null)return null;
        String raw=captured.raw();
        var rows=switch(slot) {
            // The native berry tree script supplies the stem and prints any
            // following のみ separately. The item lexicon uses the full name.
            case "ITEM","OLD_ITEM" -> lexicalRows(raw,"item",game,true);
            case "BERRY" -> lexicalRows(raw+"のみ","item",game,true);
            default -> nodes(data.path("itemPockets")).stream()
            .filter(row->applicable(row,game)&&project(raw,true).key.equals(project(row.path("japanese").asText(),true).key)).toList();
        };
        String chinese=unique(rows.stream().map(row->row.path("chinese").asText()).filter(s->!s.matches(".*[\\\\\\[\\]{}].*")).toList());
        var citations=lexicalEvidence(rows);
        return chinese==null||citations.isEmpty()?null:new Binding(token,slot,raw,chinese,captured.start(),captured.end(),"current_value",citations);
    }
    private Binding dynamicBinding(String token,String slot,Hit hit,String observed,String game,boolean translateNames) {
        if(slot.equals("ITEM")||slot.equals("OLD_ITEM")||slot.equals("BERRY"))return acquisitionBinding(token,slot,hit,game);
        if(slot.equals("PLAYER")||slot.equals("KUN")) {
            var spec=JsonNodeFactory.instance.objectNode().put("from","capture").put("slot",slot)
                .put("category",slot.equals("KUN")?"honorific":"player");
            return value(token,spec,hit,observed,game,translateNames);
        }
        var captured=hit.captures().stream().filter(c->c.slot().equals(slot)).findFirst().orElse(null);
        if(captured==null)return null;
        String raw=captured.raw(),key=project(raw,true).key;
        if(slot.endsWith("NAME_GLYPH"))
            return raw.codePointCount(0,raw.length())==1&&allowed.indexOf(raw)>=0?
                new Binding(token,slot,raw,raw,captured.start(),captured.end(),"current_value",List.of()):null;
        if(slot.equals("EASY_CHAT")||slot.equals("NEW_TREND")) {
            var name=easyChatName(raw,game);
            return name==null?null:new Binding(token,slot,raw,name.value(),captured.start(),captured.end(),"current_value",name.sources());
        }
        if(slot.equals("ID_NUMBER")||slot.equals("MEASUREMENT")) {
            boolean valid=slot.equals("ID_NUMBER")?raw.matches("[0-9０-９]{5}"):raw.matches("[0-9０-９]{1,4}(?:[.．][0-9０-９]{1,2})?");
            return valid?new Binding(token,slot,raw,raw,captured.start(),captured.end(),"current_value",List.of()):null;
        }
        if(Set.of("AMOUNT","QUANTITY","COUNT","SECOND_COUNT","LEVEL","BLOCK_VALUE","FEEL_VALUE").contains(slot)) {
            if(!raw.matches("[0-9０-９]+"))return null;
            if(Set.of("BLOCK_VALUE","FEEL_VALUE").contains(slot)?key.length()>3||Integer.parseInt(key)>255:
                !slot.endsWith("COUNT")&&!key.matches("[1-9][0-9]*"))return null;
            if(slot.equals("LEVEL")&&Integer.parseInt(key)>100)return null;
            return new Binding(token,slot,raw,raw,captured.start(),captured.end(),"current_value",List.of());
        }
        if(slot.endsWith("POKEMON")||slot.equals("TRAINER_NAME")||slot.endsWith("LINK_NAME")) {
            if(raw.chars().anyMatch(c->allowed.indexOf(c)<0))return null;
            String kind=slot.equals("TRAINER_NAME")?"trainer_name":slot.endsWith("POKEMON")?"species":null;
            var name=translateNames&&kind!=null?typedName(raw,kind,game):new Name(raw,raw,List.of());
            return new Binding(token,slot,raw,name.value,captured.start(),captured.end(),"current_value",name.sources);
        }
        if(slot.equals("ACTOR")||slot.endsWith("_ACTOR")) {
            var spec=JsonNodeFactory.instance.objectNode().put("from","capture").put("slot",slot).put("category","actor");
            return value(token,spec,hit,observed,game,translateNames);
        }
        String kind=switch(slot) {
            case "MOVE","FIELD_MOVE" -> "move";
            case "ABILITY","DEFENDER_ABILITY","ATTACKER_ABILITY","AFFECTED_ABILITY" -> "ability";
            case "TYPE" -> "type";
            case "LOCATION" -> "location";
            case "CONTEST_CATEGORY" -> "contest_category";
            case "CONTEST_RANK" -> "contest_rank";
            case "DECOR","SECOND_DECOR" -> "decoration";
            case "TRAINER_CLASS" -> "trainer_class";
            case "STARTER" -> "species";
            case "POKEBLOCK" -> "pokeblock";
            case "CONTEST_STAT" -> "contest_stat";
            default -> null;
        };
        var rows=kind!=null?lexicalRows(raw,kind,game,true):nodes(data.path("desktopTerms")).stream()
            .filter(r->r.path("role").asText().equals(slot)&&applicable(r,game)&&project(r.path("japanese").asText(),true).key.equals(key)).toList();
        String chinese=unique(rows.stream().map(row->row.path("chinese").asText()).toList());
        var citations=lexicalEvidence(rows);
        return chinese==null||citations.isEmpty()?null:new Binding(token,slot,raw,chinese,captured.start(),captured.end(),"current_value",citations);
    }
    private Name easyChatName(String raw,String game) {
        var whole=lexicalRows(raw,"easy_chat",game,true);
        if(!whole.isEmpty()) {
            String output=unique(whole.stream().map(r->r.path("chinese").asText()).toList());
            return output==null?null:new Name(raw,output,lexicalEvidence(whole));
        }
        String[] words=raw.split("[ 　]+");
        if(words.length!=2)return null;
        var first=typedName(words[0],"easy_chat",game);
        var second=typedName(words[1],"easy_chat",game);
        if(first.sources().isEmpty()||second.sources().isEmpty())return null;
        var citations=new ArrayList<>(first.sources());
        citations.addAll(second.sources());
        return new Name(raw,first.value()+" "+second.value(),List.copyOf(citations));
    }
    private Name typedName(String raw,String kind,String game) {
        var rows=lexicalRows(raw,kind,game,true);
        String value=unique(rows.stream().map(row->row.path("chinese").asText()).filter(s->!INVALID.matcher(s).find()).toList());
        return value==null?new Name(raw,raw,List.of()):new Name(raw,value,lexicalEvidence(rows));
    }
    private List<Hit> hits(JsonNode contract,String raw,String game) {
        var p=project(raw,true);var hits=new ArrayList<Hit>();
        for(var t:data.path("generic"))if(t.path("qid").asText().equals(contract.path("qid").asText())&&applicable(t,game)&&window(contract,t)&&t.path("fixed").asDouble()/Math.max(1,p.key.length())>=.25) {
            var work=new int[2];enumerate(t,t.path("tokens"),0,0,p,raw,new ArrayList<>(),new HashMap<>(),hits,work,false,contract.path("qid").asText(),0);
            if(work[0]>4096)throw new MatchingLimit();
        }
        for(var m:data.path("battle")) {
            String qid=contract.path("qid").asText();if(!nodes(m.path("sourceQids")).stream().anyMatch(n->n.asText().equals(qid)))continue;
            var w=m.path("sourceWindow");if(w.isMissingNode()){var n=JsonNodeFactory.instance.objectNode();n.put("page",0).put("lineStart",0).put("lineCount",raw.split("\n",-1).length);w=n;}
            if(!window(contract,w))continue;boolean mismatch=false;for(var it=contract.path("conditions").fields();it.hasNext();){var e=it.next();if(m.path("meaning").has(e.getKey())&&!m.path("meaning").get(e.getKey()).equals(e.getValue()))mismatch=true;}if(mismatch)continue;
            var work=new int[2];enumerate(m,m.path("tokens"),0,0,p,raw,new ArrayList<>(),new HashMap<>(),hits,work,true,qid,0);
            if(work[0]>10000)throw new MatchingLimit();
        }
        return hits;
    }
    private static boolean window(JsonNode c,JsonNode t) {
        var windows=c.has("windows")?nodes(c.get("windows")):List.of(c.path("window"));
        return windows.stream().anyMatch(w->w.path("page").asInt()==t.path("page").asInt()&&w.path("lineStart").asInt()==t.path("lineStart").asInt()&&w.path("lineCount").asInt()==t.path("lineCount").asInt());
    }
    private void enumerate(JsonNode model,JsonNode tokens,int index,int offset,Projection p,String raw,List<Capture> captures,Map<String,JsonNode> typed,List<Hit> out,int[] work,boolean battle,String qid,int ignored) {
        if(++work[0]>(battle?10000:4096)||work[1]>=(battle?32:16)){work[0]=Integer.MAX_VALUE/2;return;}
        if(index==tokens.size()) {
            if(offset!=p.key.length())return;work[1]++;var meaning=model.path("meaning").isObject()?((ObjectNode)model.get("meaning")).deepCopy():JsonNodeFactory.instance.objectNode();typed.forEach(meaning::set);
            var mapped=new ArrayList<Capture>();for(var c:captures)mapped.add(new Capture(model.path("sourceSlotMaps").path(qid).path(c.slot).asText(c.slot),c.raw,c.start,c.end));
            var w=battle?model.path("sourceWindow"):model;out.add(new Hit(qid,w.path("page").asInt(),w.path("lineStart").asInt(),w.path("lineCount").asInt(raw.split("\n",-1).length),mapped,meaning,model));return;
        }
        var t=tokens.get(index);
        if(t.path("lineBreak").asBoolean()) {
            if(offset>0&&offset<p.offsets.size()&&raw.substring(p.offsets.get(offset-1)+1,p.offsets.get(offset)).contains("\n"))
                enumerate(model,tokens,index+1,offset,p,raw,captures,typed,out,work,battle,qid,0);
            return;
        }
        String literal=battle?t.path("type").asText().equals("literal")?t.path("key").asText():null:nullable(t.get("literal"));
        if(literal!=null){
            if(!p.key.startsWith(literal,offset))return;
            if(battle)for(var b:t.path("lineBreaks")){int at=offset+b.asInt();if(at<=0||at>=p.key.length()||!raw.substring(p.offsets.get(at-1)+1,p.offsets.get(at)).matches("(?s).*[\\r\\n].*"))return;}
            enumerate(model,tokens,index+1,offset+literal.length(),p,raw,captures,typed,out,work,battle,qid,0);return;
        }
        int max=battle?t.path("type").asText().equals("number")?t.path("maxDigits").asInt():t.path("maxCharacters").asInt(14):t.path("maxCharacters").asInt(64);
        if(battle&&t.path("type").asText().equals("choice"))max=nodes(t.path("choices")).stream().mapToInt(c->c.path("key").asText().length()).max().orElse(0);
        for(int end=offset+1;end<=Math.min(p.key.length(),offset+max);end++) {
            String value=p.key.substring(offset,end);int a=p.offsets.get(offset),b=p.offsets.get(end-1)+1;String observed=raw.substring(a,b),slot=t.path("slot").asText();
            var extra=new HashMap<>(typed);var typedOptions=new ArrayList<Map<String,JsonNode>>();typedOptions.add(extra);boolean valid=true;
            if(observed.contains("�")||observed.contains("\uE000")||observed.contains("\uE001"))continue;
            if(battle) {
                String kind=t.path("type").asText();
                if(kind.equals("choice")) {
                    var choices=nodes(t.path("choices")).stream().filter(c->c.path("key").asText().equals(value)).toList();if(choices.isEmpty()||observed.contains("\n")||observed.contains("\r"))continue;
                    typedOptions.clear();for(var choice:choices){var branch=new HashMap<>(typed);for(var fields=choice.path("meaning").fields();fields.hasNext();){var e=fields.next();branch.put(e.getKey(),e.getValue());}typedOptions.add(branch);}
                } else if(kind.equals("number")) {
                    if(!value.matches("0|[1-9][0-9]*")||!observed.matches("[0-9０-９]+"))continue;
                    extra.put(t.path("field").asText(),JsonNodeFactory.instance.numberNode(Long.parseLong(value)));
                } else {
                    if(observed.contains("\n")||observed.contains("\r")||value.chars().anyMatch(c->allowed.indexOf(c)<0))continue;
                    String name=value;if(t.path("parsePrefix").asBoolean(true))for(var prefix:variables.path("battleTemplates").path("actor").path("prefixes")){String k=project(prefix.path("text").asText(),true).key;if(value.startsWith(k)&&value.length()>k.length()){name=value.substring(k.length());break;}}
                    if(name.length()>t.path("maxCharacters").asInt(10))continue;
                }
            } else {
                if(t.path("singleLine").asBoolean()&&(observed.contains("\n")||observed.contains("\r")))continue;
                if(t.has("choices")&&!nodes(t.get("choices")).stream().anyMatch(c->c.asText().equals(value)))continue;
                if(t.has("terms")&&(observed.contains("\n")||observed.contains("\r")||nodes(t.get("terms")).stream().noneMatch(c->applicable(c,"both")&&c.path("key").asText().equals(value))))continue;
            }
            for(var c:captures)if(c.slot.equals(slot)&&!c.raw.replace("\n","").replace("\r","").equals(observed.replace("\n","").replace("\r","")))valid=false;
            if(!valid)continue;
            var next=new ArrayList<>(captures);next.add(new Capture(slot,observed,a,b));for(var option:typedOptions)enumerate(model,tokens,index+1,end,p,raw,next,option,out,work,battle,qid,0);
            if(work[0]>10000){out.clear();return;}
        }
    }
    private Bound bind(String raw,String type,String game,boolean translateNames) {
        if(raw.length()>512)return null;var results=new ArrayList<Bound>();
        for(var f:contracts.getOrDefault(type,List.of()))for(var hit:hits(f,raw,game)) {
            boolean valid=true;for(var it=f.path("conditions").fields();it.hasNext();){var e=it.next();if(!Objects.equals(hit.meaning.get(e.getKey()),e.getValue()))valid=false;}
            var equivalence=f.path("equivalentWording");
            if(equivalence.has("event")&&!hit.meaning.path("event").equals(equivalence.get("event")))valid=false;if(!valid)continue;
            var outputs=new LinkedHashMap<String,String>();var allCs=new ArrayList<JsonNode>();var allBindings=new ArrayList<Binding>();
            for(String g:games(game)) {
                var bindings=new LinkedHashMap<String,Binding>();
                for(var it=f.path("bindings").fields();it.hasNext();){var e=it.next();var b=value(e.getKey(),e.getValue(),hit,raw,g,translateNames);if(b==null){valid=false;break;}bindings.put(e.getKey(),b);}
                if(!valid)break;var cs=citations(f,g);String chinese=unique(cs.stream().map(c->render(c.path("quote").asText(),bindings)).toList());if(chinese==null){valid=false;break;}
                if(equivalence.has("selection")) {
                    var preferred=citations(f,equivalence.path("selection").asText());
                    String preferredWording=unique(preferred.stream().map(c->render(c.path("quote").asText(),bindings)).toList());
                    if(preferredWording!=null) {
                        chinese=preferredWording;
                        allCs.addAll(preferred);
                    }
                }
                outputs.put(g,chinese);allCs.addAll(cs);allBindings.addAll(bindings.values());
            }
            if(valid) {
                String chinese=unique(outputs.values());
                if(chinese!=null)results.add(new Bound(chinese,allCs,allBindings,f.path("id").asText()));
            }
        }
        if(unique(results.stream().map(Bound::output).toList())==null)return null;
        var first=results.getFirst();return new Bound(first.output,results.stream().flatMap(r->r.citations.stream()).distinct().toList(),results.stream().flatMap(r->r.bindings.stream()).distinct().toList(),first.family);
    }
    private Binding value(String token,JsonNode spec,Hit c,String raw,String game,boolean translateNames) {
        String from=spec.path("from").asText(),slot=spec.path("slot").asText();
        if(from.equals("capture")||from.equals("lexical_capture")) {
            var matches=c.captures.stream().filter(b->b.slot.equals(slot)).distinct().toList();if(matches.size()!=1)return null;var b=matches.getFirst();
            if(b.start<0||b.end>raw.length()||!raw.substring(b.start,b.end).equals(b.raw)||b.raw.matches("(?s).*[\\r\\n\\[\\]{}\\\\�].*"))return null;
            if(from.equals("lexical_capture"))return termBinding(token,slot,b.raw,b.start,b.end,game,spec.path("kind").asText(),null,spec.path("allowedQids"));
            if(translateNames&&c.qid().equals("rs.common.strings.gContestStatsText_ThrowAwayPrompt")) {
                var block=typedName(b.raw,"pokeblock",game);
                return block.sources.isEmpty()?null:new Binding(token,slot,b.raw,block.value,b.start,b.end,"current_value",block.sources);
            }
            String category=spec.path("category").asText();int length=b.raw.replace(" ","").replace("　","").codePointCount(0,b.raw.replace(" ","").replace("　","").length());
            if(category.equals("number")){if(!b.raw.matches("[0-9０-９]{1,5}"))return null;}
            else if(category.equals("honorific")){if(!Set.of("くん","ちゃん").contains(b.raw))return null;}
            else {
                int prefix=0;if(category.equals("actor"))for(var p:variables.path("battleTemplates").path("actor").path("prefixes")){String k=project(p.path("text").asText(),true).key;if(project(b.raw,true).key.startsWith(k)){prefix=k.length();break;}}
                if(length-prefix<1||length-prefix>(category.equals("player")?5:category.equals("display_term")?16:10)||b.raw.chars().anyMatch(ch->allowed.indexOf(ch)<0))return null;
            }
            var n=!translateNames?new Name(b.raw,b.raw,List.of()):switch(category) {
                case "actor" -> actorName(b.raw,game);
                case "player" -> slot.matches("B_TRAINER[12]_NAME")&&!lexicalRows(b.raw,"trainer_name",game,true).isEmpty()
                    ?typedName(b.raw,"trainer_name",game):name(b.raw,null,game);
                // KUN is a Japanese grammatical suffix. Keep the observed name
                // in the original Chinese address without adding a new title.
                case "honorific" -> new Name(b.raw,"",List.of());
                default -> new Name(b.raw,b.raw,List.of());
            };
            String evidence=translateNames&&category.equals("honorific")?"localized_address_suffix":slot.equals("PLAYER")?"current_frame":"current_value";
            return new Binding(token,slot,b.raw,n.value,b.start,b.end,evidence,n.sources);
        }
        if(from.equals("normal_experience_empty"))return c.meaning.path("event").asText().equals("experience_gain")&&!c.meaning.path("boostedWording").asBoolean(true)?new Binding(token,"","","",-1,-1,"native_normal_component",List.of()):null;
        String qid=null,kind=spec.path("kind").asText();
        if(from.equals("meaning_term"))qid=nullable(c.meaning.get(spec.path("field").asText()));
        if(from.equals("model_component")&&c.meaning.path("event").asText().equals("stat_change")&&Math.abs(c.meaning.path("delta").asInt())==1&&c.model.path("componentSources").size()==2){qid=c.model.path("componentSources").get(spec.path("index").asInt()).asText();kind="original_component";}
        return qid==null?null:termBinding(token,"",null,-1,-1,game,kind,qid,null);
    }
    private Binding termBinding(String token,String slot,String raw,int start,int end,String game,String kind,String qid,JsonNode allowedQids) {
        var ts=nodes(variables.path("terms")).stream().filter(t->t.path("game").asText().equals(game)&&t.path("kind").asText().equals(kind)&&(qid==null?project(t.path("japanese").asText(),true).key.equals(project(raw,true).key):t.path("qid").asText().equals(qid))&&(allowedQids==null||allowedQids.isMissingNode()||nodes(allowedQids).stream().anyMatch(q->q.asText().equals(t.path("qid").asText())))).toList();
        String value=unique(ts.stream().map(t->t.path("chinese").asText()).toList());if(value==null)return null;
        return new Binding(token,slot,raw,value,start,end,"source_term",ts.stream().flatMap(t->nodes(t.path("citations")).stream()).toList());
    }
    private static String render(String quote,Map<String,Binding> values) {
        var out=new StringBuilder();var matcher=TOKEN.matcher(quote);int at=0;
        while(matcher.find()){out.append(display(quote.substring(at,matcher.start())));var b=values.get(matcher.group());if(b==null)return null;out.append(b.value);at=matcher.end();}
        return out.append(display(quote.substring(at))).toString();
    }
    private Result nativeField(Unit u,String type,String game) {
        if(u.raw().contains("\n")||u.raw().contains("\r"))return null;var p=project(u.raw(),true);var results=new ArrayList<Result>();
        for(var f:visible.path("nativeFields").path("fields")) {
            if(!f.path("type").asText().equals(type))continue;String op=f.path("operation").asText(),source=project(f.path("source").path("japanese").asText().replaceAll("\\[(?:PALETTE [0-9]+)\\]",""),true).key;
            String observed=null;List<JsonNode> locations=List.of();int a=-1,b=-1;
            if(op.equals("original_location_then_literal")){
                int at=source.indexOf("[STR_VAR_1]");if(at<0)continue;String before=source.substring(0,at),after=source.substring(at+11);if(!p.key.startsWith(before)||!p.key.endsWith(after)||p.key.length()<=before.length()+after.length())continue;
                a=before.length();b=p.key.length()-after.length();String k=p.key.substring(a,b);
                locations=nodes(f.path("locations")).stream().filter(l->project(l.path("japanese").asText(),true).key.equals(k)).toList();
                if(locations.isEmpty())continue;
            }else if(op.equals("overwrite_original_final_two_zeroes")){
                int at=source.indexOf("00");if(at<0||!p.key.startsWith(source.substring(0,at))||!p.key.endsWith(source.substring(at+2)))continue;a=at;b=p.key.length()-(source.length()-at-2);if(b<=a||!p.key.substring(a,b).matches("[1-9][0-9]?"))continue;
            }else if(op.equals("original_level_marker_value_comma")){
                if(!p.key.startsWith("Lv")||!p.key.endsWith(source))continue;a=2;b=p.key.length()-source.length();if(b<=a||!p.key.substring(a,b).matches("[1-9][0-9]?|100"))continue;
            }else {if(!p.key.startsWith(source))continue;a=source.length();b=p.key.length();if(b<=a||!p.key.substring(a,b).matches("0|[1-9][0-9]{0,9}"))continue;}
            if(a<0||b<=a||b>p.offsets.size())continue;observed=u.raw().substring(p.offsets.get(a),p.offsets.get(b-1)+1);if(locations.isEmpty()&&!observed.matches("[0-9０-９]+"))continue;
            var outputs=new ArrayList<String>();var cs=new ArrayList<JsonNode>();boolean valid=true;
            var possibleGames=games(game);
            if(game.equals("both")&&!locations.isEmpty()&&locations.stream().allMatch(l->l.path("versionEvidence").asBoolean())) {
                var literalGames=locations.stream().map(l->l.path("game").asText()).distinct().toList();
                if(literalGames.size()==1)possibleGames=literalGames;
            }
            for(String g:possibleGames){
                var quotes=citations(f,g);var places=locations.stream().flatMap(l->citations(l,g).stream()).toList();String quote=unique(quotes.stream().map(c->c.path("quote").asText()).toList()),place=unique(places.stream().map(c->c.path("quote").asText()).toList());
                if((op.equals("original_location_then_literal")||op.equals("overwrite_original_final_two_zeroes"))&&quote==null||!locations.isEmpty()&&place==null){valid=false;break;}
                outputs.add(op.equals("original_location_then_literal")?place+quote:op.equals("overwrite_original_final_two_zeroes")?quote.substring(0,quote.length()-2)+observed:op.equals("original_level_marker_value_comma")?"Lv"+observed+f.path("source").path("english").asText():observed);cs.addAll(quotes);cs.addAll(places);
                for(var location:locations)for(var term:location.path("termCitations"))if(applicable(term,g))cs.add(term);
            }
            String chinese=unique(outputs);if(valid&&chinese!=null)results.add(output(u,chinese,"original_rsc_native_field","reviewed_original_native_printing",f.path("id").asText(),cs,List.of(),true));
        }
        return unique(results.stream().map(Result::output).toList())==null?null:results.getFirst();
    }
}
