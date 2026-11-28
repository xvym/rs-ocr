import fs from 'node:fs';
import path from 'node:path';
import {fileURLToPath} from 'node:url';
import {loadS6Probe} from './s6_corpus_probe.mjs';
import {sha256} from './corpus_common.mjs';
import {project} from './japanese_source_matcher.mjs';
import {applyDialogueAmbiguityReview,compileDialogueWindows,introNameConfirmation,recoverReviewedDialogueVersions,registerCompleteDialogueWindows} from './dialogue_windows.mjs';
import {applyEarlyDialogue} from './dialogue_early.mjs';
import {compileDesktopFields} from './desktop_translation_fields.mjs';
import {compileDynamicTemplates} from './desktop_dynamic_templates.mjs';
import {prepareDialogueSources} from './dialogue_source_inputs.mjs';
import {desktopWindowKinds,hiddenBufferCandidates,parseHashedDialogueReview,preferSharedRubyWording,verifyDesktopCitations,verifyDialogueQuotes} from './desktop_translation_coverage.mjs';

// Development-only compilation. The desktop runs these data with Java, without
// Node, a ROM, upstream checkout, screenshot IDs or acceptance answers.
const root=path.resolve(path.dirname(fileURLToPath(import.meta.url)),'..');
const {pack,visibleProbe,manifest,correspondenceIndex}=loadS6Probe(root),matcher=visibleProbe.variables.matcher;
const generic=matcher.templates.map(({record,tokens,page,lineStart,lineCount,fixed})=>({qid:record.qid,game:record.game,tokens,page,lineStart,lineCount,fixed}));
const battle=matcher.battle.models.map(({regex,...model})=>model);
const dialogueReview=JSON.parse(fs.readFileSync(path.join(root,'corpus/visible-windows/dialogue-windows.json'),'utf8'));
const scriptReview=parseHashedDialogueReview(fs.readFileSync(path.join(root,'corpus/visible-windows/dialogue-script-review.json'),'utf8'));
const ambiguityReview=JSON.parse(fs.readFileSync(path.join(root,'corpus/visible-windows/dialogue-ambiguity-review.json'),'utf8'));
const battleUsage=JSON.parse(fs.readFileSync(path.join(root,'corpus/visible-windows/battle-dialogue-usage.json'),'utf8'));
const pinnedArchive=JSON.parse(fs.readFileSync(path.join(root,'corpus/sources.json'),'utf8')).sources.find(s=>s.path==='source archive');
if(battleUsage.schemaVersion!==1||battleUsage.commit!==pinnedArchive.commit)throw Error('Invalid battle dialogue usage index');
const earlyBoundaries=parseHashedDialogueReview(fs.readFileSync(path.join(root,'corpus/visible-windows/dialogue-early-boundaries.json'),'utf8'));
const recoveredDialogue=recoverReviewedDialogueVersions(pack.sourceRecords,pack.candidates,scriptReview);
const sourceRecords=[...pack.sourceRecords,...recoveredDialogue];
const original=JSON.parse(fs.readFileSync(path.join(root,'outputs/s6-corpus/provenance.json'),'utf8'));
const {records:originalRecords}=original;
const {extras,audit:unregisteredDialogue,versionLocations,recoveredCandidates}=prepareDialogueSources(original,sourceRecords,
  correspondenceIndex,battleUsage);
const fields=compileDesktopFields(root,{...pack,sourceRecords,candidates:[...pack.candidates,...recoveredCandidates]},
  visibleProbe.pack,correspondenceIndex,versionLocations);
const dialogue=compileDialogueWindows([...sourceRecords,...extras],dialogueReview,visibleProbe.pack.rules,scriptReview);
applyDialogueAmbiguityReview([...sourceRecords,...extras],dialogue.compiled,ambiguityReview);
const sourceIds=new Set(sourceRecords.map(row=>row.id));
const earlyDialogue=applyEarlyDialogue({...dialogue,compiled:dialogue.compiled.filter(row=>sourceIds.has(row.qid+':'+row.game))},
  originalRecords,earlyBoundaries,pack.candidates);
const completeDialogueWindows=registerCompleteDialogueWindows(dialogue.compiled,sourceRecords);
const intro=dialogue.compiled.filter(row=>row.qid.startsWith('rs.script.birch_speech.')&&!row.qid.endsWith('.gBirchSpeech_SoItsPlayer')).map(row=>({...row,type:'intro_dialog',
  windows:row.windows.map(window=>({...window}))}));
intro.push(...introNameConfirmation(originalRecords,pack.candidates));
applyDialogueAmbiguityReview(sourceRecords,intro,{schemaVersion:1,groups:[],transitions:ambiguityReview.introTransitions});
const candidates=new Map(fields.candidates.map(candidate=>[candidate.id,candidate]));
const dynamic=compileDynamicTemplates(originalRecords,candidates,correspondenceIndex);
const reviewedBattleDefeats=new Set(dynamic.rows
  .filter(row=>row.mode==='whole_static_record'&&row.types.includes('battle_message'))
  .map(row=>row.qid+':'+row.game));
const battleDialogue=dialogue.compiled.filter(row=>battleUsage.rows[row.qid]?.[row.game]&&
    !reviewedBattleDefeats.has(row.qid+':'+row.game))
  .map(row=>({...row,type:'battle_message',usage:battleUsage.rows[row.qid][row.game],
    windows:row.windows.map(({transitionFrom,earlyPart,equivalentPart,...window})=>window)}));
const completeDefeats=sourceRecords.filter(row=>battleUsage.rows[row.qid]?.[row.game]&&
    !reviewedBattleDefeats.has(row.qid+':'+row.game)&&row.mode==='whole_static_record'&&!/\\[rc]/.test(row.japanese)&&
    row.matchText.split('\n').length<=2)
  .map(row=>({...row,types:['battle_message'],matchLines:row.tokens.length===1?
    row.matchText.split('\n').map(line=>project(line,{display:true}).key):undefined}));
const desktopRecords=[...fields.desktopRecords,...dynamic.rows,...completeDefeats];
const includedTypes=[...JSON.parse(fs.readFileSync(path.join(root,'corpus/visible-windows/policy.json'),'utf8')).scopeIncludedTypes,
  'intro_dialog','field_dialog_choice','blender_message'];
const additionalLexicalWindows=desktopWindowKinds(includedTypes,{
  summary_battle_moves:['type','move','summary_return'],summary_move_description:['move_description','summary_label'],
  summary_contest_moves:['move','summary_return'],summary_contest_description:['summary_label'],summary_contest_effect:[],
  block_title:[],block_list:[],block_flavors:[],blender_message:[],blender_choice:[],field_dialog_choice:[],
  battle_choice:[],shop_choice:[],block_choice:[],condition_choice:[],
  condition_message:[],condition_title:[],condition_hint:['nature'],condition_identity:['species'],condition_graph:[],
  profile_editor:[],berry_tag_description:[],
},desktopRecords);
verifyDesktopCitations(desktopRecords,candidates);
const dialogueWindows=[...dialogue.compiled,...intro,...battleDialogue,...dynamic.scrollDialogue];
const verifiedDialogueQuotes=verifyDialogueQuotes(dialogueWindows,candidates);
const sharedWording=preferSharedRubyWording(originalRecords,fields.lexicon,fields.visible.variableBindings.terms,
  [...fields.sourceRecords,...desktopRecords],dialogueWindows,candidates);
for(const {qid,equivalentWording,citations} of fields.visible.variableBindings.contracts) {
  if(!equivalentWording)continue;
  const chosen=citations.find(citation=>citation.game===equivalentWording.selection)?.quote;
  const alternate=citations.find(citation=>citation.game!==equivalentWording.selection)?.quote;
  if(chosen&&alternate&&chosen!==alternate)sharedWording.push({qid,channel:'binding_template',chosen,alternate});
}
const data={schemaVersion:1,translationPolicy:pack.translationPolicy,sourceSelection:'unique_original_rsc_text',semanticDifferenceFallback:false,
  s6Complete:false,units:pack.units,rscSources:pack.rscSources,...fields,
  candidates:[...candidates.values()],desktopRecords,desktopTerms:dynamic.terms,
  generic,battle,dialogueWindows,
  includedTypes,additionalLexicalWindows,
  s6ManifestSha256:sha256(fs.readFileSync(path.join(root,'outputs/s6-corpus/build-manifest.json')))};
const target=path.join(root,'desktop/target/generated-resources/translation');fs.mkdirSync(target,{recursive:true});
fs.writeFileSync(path.join(root,'desktop/target/dialogue-window-review.json'),JSON.stringify({schemaVersion:1,
  coverage:dialogue.coverage,recoveredRecords:recoveredDialogue.map(({qid,game,candidateIds})=>({qid,game,candidateIds})),
  unregisteredDialogue,records:dialogue.queue},null,2)+'\n');
fs.writeFileSync(path.join(root,'desktop/target/dialogue-early-review.json'),JSON.stringify({schemaVersion:1,decisions:earlyDialogue},null,2)+'\n');
const sourceRegistration=JSON.parse(fs.readFileSync(path.join(root,'outputs/s6-corpus/source-registration.json'),'utf8'));
const earlyDecisions={};
for(const {reason} of earlyDialogue)earlyDecisions[reason]=(earlyDecisions[reason]??0)+1;
const usableBattleIds=new Set([...battleDialogue.filter(row=>row.windows.some(window=>window.parts.length)),
  ...desktopRecords.filter(row=>row.types.includes('battle_message'))].map(row=>row.qid+':'+row.game));
const battleSourceGaps=Object.entries(battleUsage.rows).flatMap(([qid,versions])=>
  Object.keys(versions).filter(game=>!usableBattleIds.has(qid+':'+game)).map(game=>({qid,game})));
const coverage={schemaVersion:1,sourceRegistration:sourceRegistration.summary,dialogueWindows:dialogue.coverage,
  completeDialogueWindows,verifiedDialogueQuotes,earlyDecisions,sharedWording,
  battleDialogue:{indexed:battleDialogue.length,sourceUses:Object.keys(battleUsage.rows).length,unmatchedSymbols:battleUsage.unmatched,
    versionsWithoutReviewedOutput:battleSourceGaps},
  hiddenBufferCandidates:hiddenBufferCandidates(originalRecords,pack.candidates,desktopRecords)};
fs.writeFileSync(path.join(root,'desktop/target/translation-coverage.json'),JSON.stringify(coverage,null,2)+'\n');
const bytes=Buffer.from(JSON.stringify(data));fs.writeFileSync(path.join(target,'runtime.json'),bytes);
fs.writeFileSync(path.join(target,'manifest.json'),JSON.stringify({schemaVersion:1,translationPolicy:pack.translationPolicy,sha256:sha256(bytes),
  s6ManifestSha256:data.s6ManifestSha256,s6Inputs:manifest.outputs.map(({file,sha256})=>({file,sha256})),generatedChineseRecords:0,rewrittenChineseRecords:0},null,2)+'\n');
console.log(JSON.stringify({resourceBytes:bytes.length,originalTemplates:data.visible.variableBindings.contracts.length,genericPatterns:generic.length,
  battlePatterns:battle.length,reviewedDynamicWindows:dynamic.rows.length,dialogue:dialogue.coverage,s6Complete:false}));
