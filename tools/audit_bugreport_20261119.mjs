import fs from 'node:fs';
import path from 'node:path';
import {fileURLToPath} from 'node:url';
import {sha256} from './corpus_common.mjs';
import {sourcePrint} from './source_records.mjs';
import {printedWindows} from './dialogue_windows.mjs';
import {project} from './japanese_source_matcher.mjs';

// Read-only corpus investigation. No proposed correspondence is published here.
const root=path.resolve(path.dirname(fileURLToPath(import.meta.url)),'..');
const read=file=>JSON.parse(fs.readFileSync(path.join(root,file),'utf8'));
const out=path.join(root,'reports/bugreport-20261119');fs.mkdirSync(out,{recursive:true});
const original=read('outputs/s6-corpus/provenance.json');
const runtime=read('desktop/target/generated-resources/translation/runtime.json');
const registration=read('outputs/s6-corpus/source-registration.json');
const replay=read('reports/bugreport-20261119/replay.json');
const records=new Map(original.records.map(r=>[r.qid,r]));
const key=text=>project(text,{display:true}).key;
const direct=[...runtime.sourceRecords,...runtime.desktopRecords];
const candidates=qid=>original.candidates.filter(c=>c.qid===qid);
const sourceInfo=qid=>({qid,japanese:records.get(qid)?.japanese,
  candidates:candidates(qid).map(({id,game,chinese,sourceId,sourceLine,sourceSymbol,evidence})=>({id,game,chinese,sourceId,sourceLine,sourceSymbol,evidence})),
  registration:registration.inventory.filter(r=>r.qid===qid),
  directTypes:direct.filter(r=>r.qid===qid).map(({game,types,mode})=>({game,types,mode})),
  windowTypes:runtime.dialogueWindows.filter(r=>r.qid===qid).map(({game,type})=>({game,type}))});
const observed={
  '092022-815':{category:'continuity_lost_on_blank',qids:['rs.script.birch_speech.gBirchSpeech_AhOkayYouArePlayer']},
  '093009-916':{category:'genuine_short_window_ambiguity',qids:['rs.script.LittlerootTown_BrendansHouse_1F.LittlerootTown_BrendansHouse_1F_Text_172531','rs.script.LittlerootTown_BrendansHouse_1F.LittlerootTown_MaysHouse_1F_Text_172574']},
  '094658-957':{category:'battle_cursor_wrong_column',qids:[]},
  '100036-344':{category:'clipped_room_scene_not_supported',qids:['rs.script.PetalburgCity_House1.PetalburgCity_House1_Text_17BB4A','rs.script.PetalburgCity_Gym.PetalburgCity_Gym_Text_17A653']},
  '100122-968':{category:'short_guard_before_identical_output_consensus',qids:['rs.script.LittlerootTown_BrendansHouse_1F.LittlerootTown_BrendansHouse_1F_Text_17298B','rs.script.PetalburgCity_Gym.PetalburgCity_Gym_Text_179DF6']},
  '100345-111':{category:'transition_context_lost_or_not_retained',qids:['rs.script.PetalburgCity_Gym.PetalburgCity_Gym_Text_17A2A4','rs.script.PetalburgCity_Gym.PetalburgCity_Gym_Text_17A653']},
  '100927-041':{category:'battle_defeat_registered_only_as_dialogue',qids:['rs.script.PetalburgWoods.PetalburgWoods_Text_195202']},
  '101024-186':{category:'unverified_battle_ability_slots',qids:['rs.common.battle_strings.BattleText_MadeAsleep']},
  ...Object.fromEntries(['101123-372','101125-366','101126-661'].map(t=>[t,{category:'team_variable_blocks_parent_record',qids:['rs.script.PetalburgWoods.PetalburgWoods_Text_194EE8']} ])),
  '101200-880':{category:'battle_defeat_registered_only_as_dialogue',qids:['rs.script.PetalburgWoods.PetalburgWoods_Text_194F83']},
  ...Object.fromEntries(['101206-774','101207-867','101209-464','101211-024','101212-189'].map(t=>[t,{category:'team_variable_blocks_parent_record',qids:['rs.script.PetalburgWoods.PetalburgWoods_Text_194FA4']} ])),
  '101222-919':{category:'team_variable_blocks_parent_record',qids:['rs.script.PetalburgWoods.PetalburgWoods_Text_19510A']},
};
const cases=replay.cases.map(c=>{
  const id=c.case.slice(14,24),classification=observed[id];
  if(!classification)throw Error('Unclassified new case '+c.case);
  const context=read('bugreport/'+c.case+'/context.json'),saved=read('bugreport/'+c.case+'/recognition.json');
  const ready=saved.ready.find(r=>['intro_dialog','field_dialog'].includes(r.key.region))??saved.ready[0];
  const k=ready?.key;
  const history=(context.liveMetricsCollectedAfterRequest?.events??[]).filter(e=>e.session===k?.session&&e.mappingGeneration===k?.mapping&&e.generation<=k?.generation&&e.status==='recognized').slice(-12)
    .map(({generation,region,rawJapanese})=>({generation,region,rawJapanese}));
  return {case:c.case,...classification,resourceMatches:replay.resourceVersion===c.saved.resourceVersion,
    saved:c.saved.regions.map(r=>({type:r.key,raw:r.raw,units:r.units.map(u=>({raw:u.unit.raw,chinese:u.chinese,reason:u.reason}))})),
    replay:c.probes.both.regions.map(r=>({type:r.key,raw:r.raw,units:r.units.map(u=>({raw:u.unit.raw,chinese:u.chinese,reason:u.reason}))})),
    sources:classification.qids.map(sourceInfo),history};
});
const summary={};for(const c of cases)summary[c.category]=(summary[c.category]??0)+1;
const allRegistered=new Set([...direct,...runtime.dialogueWindows].map(r=>r.qid));
const blockedDialogue=original.records.filter(r=>r.qid.startsWith('rs.script.')&&!allRegistered.has(r.qid)&&
  registration.inventory.some(i=>i.qid===r.qid&&i.status==='unverified_variable_binding'));
const teamDialogue=original.records.filter(r=>/\[(?:EVIL_TEAM|GOOD_TEAM|EVIL_LEADER|GOOD_LEADER|VERSION|EVIL_LEGENDARY|GOOD_LEGENDARY)\]/.test(r.japanese));
const teamInventory=teamDialogue.map(r=>({...sourceInfo(r.qid),notDirectlyOrWindowRegistered:!allRegistered.has(r.qid)}));
const shorts=replay.shortWindowsRuby.filter(s=>s.frame.regions[0].units.some(u=>u.reason==='original_dialogue_start_context_required'));
const shortGroups=new Map();for(const s of shorts){const k=s.type+':'+key(s.text);if(!shortGroups.has(k))shortGroups.set(k,[]);shortGroups.get(k).push(s);}
const shortRisks=[...shortGroups.values()].map(rows=>({type:rows[0].type,text:rows[0].text,
  members:rows.map(({qid,position,parts})=>({qid,position,quotes:parts.map(p=>p.quote)})),
  // This is a review queue, not permission to bypass runtime consensus.
  printedQuotes:[...new Set(rows.flatMap(r=>r.parts.map(p=>p.output?.replace(/\s+/g,''))))]}));
const mapDefeatQids=[...new Set(original.candidates.filter(c=>c.game==='ruby'&&c.sourceFile?.startsWith('data/maps/')&&/Defeat$/.test(c.sourceSymbol)).map(c=>c.qid))];
const defeatRisks=mapDefeatQids.filter(qid=>!direct.some(r=>r.qid===qid&&r.types.includes('battle_message'))).map(sourceInfo);
const abilityRecords=original.records.filter(r=>r.qid.startsWith('rs.common.battle_strings.')&&r.japanese.includes('[B_SCR_ACTIVE_ABILITY]'));
const actor='やせいの キノココ',effect='ミズゴロウ';
const substitutions={B_SCR_ACTIVE_NAME_WITH_PREFIX:actor,B_EFF_NAME_WITH_PREFIX:effect,B_SCR_ACTIVE_ABILITY:'ほうし',
  B_DEF_NAME_WITH_PREFIX:effect,B_CURRENT_MOVE:'じしん'};
const abilityProbes=[];
const abilityExamples={PreventEscape:['ソーナンス','かげふみ'],MadeAsleep:['キノココ','ほうし'],
  Poisoned2:['キノココ','ほうし'],Burned2:['マグマッグ','ほのおのからだ'],
  Paralyzed2:['ピカチュウ','せいでんき'],RainMade:['カイオーガ','あめふらし'],
  SpeedRisen:['テッカニン','かそく'],CutsAttack:['グラエナ','いかく'],
  PreventedStatLoss:['メタグロス','クリアボディ'],BlocksOther2:['ゴース','ふゆう'],
  WhipSandstorm:['バンギラス','すなおこし'],SunIntensified:['グラードン','ひでり']};
for(const r of abilityRecords) {
  const example=abilityExamples[r.qid.split('BattleText_')[1]];
  const slots={...substitutions,...(example?{B_SCR_ACTIVE_NAME_WITH_PREFIX:'やせいの '+example[0],B_SCR_ACTIVE_ABILITY:example[1]}:{})};
  const filled=r.japanese.replace(/\[([^\]]+)\]/g,(all,slot)=>slots[slot]??all);
  if(filled.includes('['))continue;
  for(const w of printedWindows(filled))abilityProbes.push({qid:r.qid,type:'battle_message',raw:w.lines.join('\n'),position:w.position,
    scope:'synthetic template reachability check; not an assertion that this species/ability/event combination occurs in game'});
}
const defeatProbes=[];
for(const qid of mapDefeatQids){const r=records.get(qid),printed=sourcePrint(r.japanese,'jp');
  if(printed.reason||printed.slots.length)continue;
  for(const w of printedWindows(r.japanese))defeatProbes.push({qid,type:'battle_message',raw:w.lines.join('\n'),position:w.position,
    scope:'sourceSymbol Defeat candidate; verify native trainerbattle argument before publication'});
}
fs.writeFileSync(path.join(out,'corpus-probes.json'),JSON.stringify([...abilityProbes,...defeatProbes],null,2)+'\n');
let corpusReplaySummary=null;
if(fs.existsSync(path.join(out,'corpus-replay.json'))) {
  const checked=read('reports/bugreport-20261119/corpus-replay.json');
  const signature=r=>JSON.stringify([r.qid,r.position,r.raw]);
  const expected=new Set([...abilityProbes,...defeatProbes].map(signature));
  const fresh=checked.resourceVersion===replay.resourceVersion&&checked.results.length===expected.size&&checked.results.every(r=>expected.has(signature(r.probe)));
  if(fresh) {
    const units=f=>f.regions.flatMap(r=>r.units);
    const count=rows=>({states:rows.length,qids:new Set(rows.map(r=>r.probe.qid)).size,
      retainedStates:rows.filter(r=>units(r.battle).some(u=>!u.chinese)).length,
      retainedQids:new Set(rows.filter(r=>units(r.battle).some(u=>!u.chinese)).map(r=>r.probe.qid)).size,
      translatedAsFieldOnly:rows.filter(r=>units(r.battle).every(u=>!u.chinese)&&units(r.field).every(u=>u.chinese)).length});
    corpusReplaySummary={ability:count(checked.results.filter(r=>r.probe.qid.includes('battle_strings'))),
      defeatCandidates:count(checked.results.filter(r=>!r.probe.qid.includes('battle_strings')))};
  }
}
const report={schemaVersion:1,scope:'18 saved cases from 2026-11-19 09:20:22 through 10:12:22 Asia/Shanghai; local corpus only',
  resourceVersion:replay.resourceVersion,corpusRecords:original.records.length,summary,cases,
  similarRisks:{shortWindows:{count:shorts.length,distinctDisplayedTexts:shortRisks.length,
    note:'Ruby source windows; includes intro copies of field entries. Guards also intentionally prevent guessing.',groups:shortRisks},
    teamVariables:{records:teamInventory.length,unregisteredRecords:teamInventory.filter(r=>r.notDirectlyOrWindowRegistered).length,inventory:teamInventory},
    unverifiedDialogueParents:{records:blockedDialogue.length,note:'No source/desktop/dialogue-window registration for this qid; other independently sourced rules may still cover identical text.',inventory:blockedDialogue.map(r=>sourceInfo(r.qid))},
    mapDefeatCandidates:{candidates:mapDefeatQids.length,withoutDirectBattleRegistration:defeatRisks.length,
      note:'Candidate labels only; call sites are not included in the local pinned source subset. Runtime probe results are separate.',inventory:defeatRisks},
    abilityMessages:{records:abilityRecords.length,inventory:abilityRecords.map(r=>sourceInfo(r.qid))}},
  verification:{sameResourceForEverySavedCase:cases.every(c=>c.resourceMatches),
    corpusReplaySummary,
    clippedSceneAnchorFits:replay.clippedSceneAnchorFits,
    inputHashes:Object.fromEntries(['outputs/s6-corpus/provenance.json','outputs/s6-corpus/source-registration.json',
      'desktop/target/generated-resources/translation/runtime.json'].map(f=>[f,sha256(fs.readFileSync(path.join(root,f)))]))},
  limitations:['Analysis only: no runtime rules or original translations were changed.',
    'History events are bounded diagnostics, not a complete stream of absent-layout and pending frames.',
    'Counts of source records, window entries and runtime failures have different denominators.']};
fs.writeFileSync(path.join(out,'analysis.json'),JSON.stringify(report,null,2)+'\n');
if(cases.length!==18||!report.verification.sameResourceForEverySavedCase)throw Error('Saved-case scope/resource mismatch');
for(const group of [report.similarRisks.unverifiedDialogueParents,report.similarRisks.teamVariables,report.similarRisks.abilityMessages])
  if(group.inventory.some(row=>typeof row.qid!=='string'||!row.japanese))throw Error('Incomplete source evidence');
console.log(JSON.stringify({cases:cases.length,summary,shortWindows:shorts.length,shortTexts:shortRisks.length,
  teamRecords:teamInventory.length,unregisteredTeamRecords:teamInventory.filter(r=>r.notDirectlyOrWindowRegistered).length,
  blockedDialogueParents:blockedDialogue.length,mapDefeatCandidates:mapDefeatQids.length,defeatRisks:defeatRisks.length,
  abilityRecords:abilityRecords.length,probes:abilityProbes.length+defeatProbes.length}));
