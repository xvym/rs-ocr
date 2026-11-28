import assert from 'node:assert/strict';
import test from 'node:test';
import {sha256} from './corpus_common.mjs';
import {applyDialogueAmbiguityReview,compileDialogueWindows,dialogueTextPair,recoverReviewedDialogueVersions,registerCompleteDialogueWindows} from './dialogue_windows.mjs';
import {applyEarlyDialogue} from './dialogue_early.mjs';
import {desktopWindowKinds,hiddenBufferCandidates,parseHashedDialogueReview,verifyDesktopCitations} from './desktop_translation_coverage.mjs';

function source(qid,japanese,chinese,game='ruby') {
  return {id:qid+':'+game,qid,japanese,chinese,game,kind:'dialogue',types:['field_dialog'],mode:'whole_static_record',
    matchText:japanese.replaceAll('\\n','\n'),candidateIds:[qid+'-'+game],bindings:{}};
}

function compile(sources,entries={},scriptRecords={}) {
  const review={schemaVersion:1,translationPolicy:'rsc-original-only-v1',records:{}};
  for(const row of sources)if(entries[row.qid])review.records[row.qid]={japaneseSha256:sha256(Buffer.from(row.japanese)),units:entries[row.qid]};
  return compileDialogueWindows(sources,review,[],{schemaVersion:1,records:scriptRecords});
}

test('paragraph counts alone do not approve a match',()=>{
  const row=source('sign','ながい　まちの　かんばん\\cみぎに　すすんでください','城镇标牌\\p请向右走。');
  const {compiled,coverage}=compile([row]);
  assert.equal(coverage.unresolvedWindows,2);
  assert.ok(compiled[0].windows.every(window=>!window.parts.length));
});

test('whole registered originals are reused only for complete matching windows',()=>{
  const complete={...source('complete','どこへ\\nいきますか？','你要去哪里？'),outputText:'你要去哪里？'};
  const partial={...source('partial','みぎに\\cむかいますか？','你要往右走吗？'),outputText:'你要往右走吗？'};
  const {compiled}=compile([complete,partial]);
  assert.equal(registerCompleteDialogueWindows(compiled,[{...complete,matchText:'むかいますか？'},partial]),0);
  assert.equal(registerCompleteDialogueWindows(compiled,[complete,partial]),1);
  assert.equal(compiled[0].windows[0].parts[0].quote,complete.chinese);
  assert.equal(compiled[0].windows[0].parts[0].output,complete.outputText);
  assert.ok(compiled[1].windows.every(window=>!window.parts.length));
});

test('reviewed visible fragments require the exact native window and an original same-page quote',()=>{
  const row=source('rs.script.example','どうぐを\\nあげるから\\rがんばって！\\cまたね！','给你一个道具。加油！\\p再见！');
  const pair=dialogueTextPair('field_dialog',row.japanese,row.chinese);
  const opening={position:0,lines:['どうぐを','あげるから'],quotes:['给你一个道具。']};
  const script={source:row.qid,spans:[[0,0,3,0,10],[1,0,1,12,15]],visibleWindows:[opening]};
  const result=compile([row],{},{[pair]:script}).compiled[0].windows[0];
  assert.equal(result.visibleParts[0].output,'给你一个道具。');
  assert.equal(result.visibleParts[0].to,2);
  for(const changed of [{...opening,quotes:['再见！']},{...opening,quotes:['领取道具。']},
    {...opening,lines:['どうぐを','がんばって！']}])
    assert.throws(()=>compile([row],{},{[pair]:{...script,visibleWindows:[changed]}}),/visible dialogue window/);
});

test('reviewed reordering can use an earlier unassigned quote, not a later or already aligned quote',()=>{
  const row=source('rs.script.example','まえの　はなし\\cいっしょに　いる\\cつぎの　はなし','共同生活，互相帮助。\\p另一个话题。');
  const pair=dialogueTextPair('field_dialog',row.japanese,row.chinese);
  const window={position:1,lines:['いっしょに　いる'],quotes:['共同生活'],reordered:true};
  const script={source:row.qid,spans:[[0,0,1,5,10],[2,0,1,12,18]],visibleWindows:[window]};
  const result=compile([row],{},{[pair]:script}).compiled[0].windows[1];
  assert.equal(result.visibleParts[0].output,'共同生活');
  for(const changed of [{...window,quotes:['互相帮助。']},{...window,quotes:['另一个话题。']},
    {...window,lines:['つぎの　はなし']}])
    assert.throws(()=>compile([row],{},{[pair]:{...script,visibleWindows:[changed]}}),/visible dialogue window/);
});

test('desktop registration and citations must be reachable from their declared windows',()=>{
  const row={qid:'shared',game:'ruby',kind:'shared_label',types:['battle_list','contest_list'],candidateIds:['original']};
  assert.deepEqual(desktopWindowKinds([],{battle_list:[],contest_list:[]},[row]),
    {battle_list:['shared_label'],contest_list:['shared_label']});
  assert.throws(()=>desktopWindowKinds([],{battle_list:[]},[row]),/Unreachable desktop translation/);
  const source={game:'ruby',chinese:'原句。',quote:'原句。',span:[0,3]};
  verifyDesktopCitations([row],new Map([['original',source]]));
  assert.throws(()=>verifyDesktopCitations([row],new Map([['original',{...source,game:'sapphire'}]])),/Unavailable/);
  assert.throws(()=>verifyDesktopCitations([row],new Map([['original',{...source,span:[1,3]}]])),/Changed/);
});

test('duplicate review keys fail instead of quietly replacing a decision',()=>{
  const hash='a'.repeat(64);
  assert.equal(parseHashedDialogueReview(`{"units":{"${hash}":1}}`).units[hash],1);
  assert.throws(()=>parseHashedDialogueReview(`{"units":{"${hash}":1,"${hash}":2}}`),/Duplicate dialogue review/);
});

test('a hidden buffer is an audit finding until both approved windows are registered',()=>{
  const qid='rs.script.test.buffer';
  const source={qid,game:'both',japanese:'わたしの\u3000[STR_VAR_1]です\\cいまは\u3000おそとです'};
  const quotes=['ruby','sapphire'].map(game=>({qid,game,chinese:'这是我的[buffer1]。\\p[buffer1]现在在外面。',
    evidence:'symbol_or_rev0_alias_and_exact_english_bytes'}));
  const rows=['ruby','sapphire'].map(game=>({qid,game,types:['field_dialog'],mode:'whole_static_record',matchLines:['いまはおそとです']}));
  assert.equal(hiddenBufferCandidates([source],quotes,rows.slice(1))[0].status,'needs_review');
  assert.equal(hiddenBufferCandidates([source],quotes,rows)[0].status,'reviewed_window_registered');
});

test('an exact unit carries evidence and requires the entire source range on a scrolling page',()=>{
  const known=source('known','きれいな　うみが　みえる\\nここから　みえる','海很美。');
  const target=source('target','きれいな　うみが　みえる\\nここから　みえる\\rつぎの　はなしです','海很美。\\l这是接下来的话。');
  const other=source('other',target.japanese,target.chinese,'sapphire');
  const {compiled}=compile([known,target,other]);
  const [first,next]=compiled[1].windows;
  assert.equal(first.parts[0].evidence,'independent_original_unit');
  assert.deepEqual(first.parts[0].witnesses,['known-ruby']);
  assert.equal(first.parts[0].quote,'海很美。');
  assert.deepEqual(next.parts,[]);
  assert.ok(compiled[2].windows.every(window=>!window.parts.length));
});

test('an unambiguous original remainder requires a verified whole-page boundary',()=>{
  const known=source('known','ながい　まちの　かんばん','城镇标牌');
  const one=source('one','ながい　まちの　かんばん\\cみぎに　すすんでください','城镇标牌\\p请向右走。');
  const two=source('two',one.japanese,'城镇标牌\\p请向右走。\\p沿路直走。');
  const {compiled}=compile([known,one,two]);
  assert.equal(compiled[1].windows[1].parts[0].evidence,'bounded_original_page');
  assert.equal(compiled[1].windows[1].parts[0].quote,'请向右走。');
  assert.deepEqual(compiled[2].windows[1].parts,[]);
});

test('identical reviewed records preserve original spans and disclose verified sequential reading',()=>{
  const a=source('first','はじめて　みることが\\nできたものは\\rこの　ひかりです','第一次看到的是这道光。');
  const b=source('copy',a.japanese,a.chinese);
  const c=source('variant',a.japanese,'第一次看到的是那道光。');
  const plan={page:0,from:0,to:3,quote:a.chinese,requiresObservedRange:true};
  const {compiled,coverage}=compile([a,b,c],{first:[plan]});
  assert.equal(compiled[1].windows[0].waitingForScroll,true);
  assert.deepEqual(compiled[1].windows[0].parts,[]);
  assert.equal(compiled[1].windows[1].parts[0].requiresObservedFrom,0);
  assert.equal(compiled[1].windows[1].parts[0].evidence,'identical_reviewed_dialogue_record');
  assert.deepEqual(compiled[2].windows[1].parts,[]);
  assert.equal(coverage.knownScrollWaitWindows,2);
  assert.equal(coverage.confirmedWaitingWindows,2);
  assert.equal(coverage.windowsNeedingAlignment,2);
});

test('a verified scroll unit can recur after a different introduction and with different wrapping',()=>{
  const known=source('known','さいしょに　みえるのは\\nひかりでは　なくて\\rおおきな　つきです','我最先看见的不是光，\\l而是一轮明月。');
  const target=source('target','まずは　ごあいさつ\\cさいしょに　みえるのは　ひかりでは\\nなくて　おおきな\\rつきです','请先让我打声招呼。\\p我最先看见的不是光，\\p而是一轮明月。');
  const unverified=source('other',target.japanese,'请先让我打声招呼。\\p我最先看见的不是光，\\p而是一轮太阳。');
  const plan={page:0,from:0,to:3,quote:known.chinese,requiresObservedRange:true};
  const {compiled}=compile([known,target,unverified],{known:[plan]});
  assert.equal(compiled[1].windows[1].confirmedWaiting,true);
  assert.equal(compiled[1].windows[2].parts[0].evidence,'independent_original_scroll_unit');
  assert.deepEqual(compiled[1].windows[2].parts[0].witnesses,['known-ruby']);
  assert.equal(compiled[1].windows[2].parts[0].quote,'我最先看见的不是光，\\p而是一轮明月。');
  assert.ok(compiled[2].windows.every(window=>!window.parts.length));
});

test('identical records can share compatible reviews from several independent records',()=>{
  const a=source('a','さいしょの　あいさつをする\\nそして、つぎの　せつめいをする\\rみんなに　おわりを　つたえる','开始打招呼。\\n接着做说明。\\l向大家道别。');
  const b=source('b',a.japanese,a.chinese);
  const c=source('c',a.japanese,a.chinese);
  const plan={page:0,from:0,to:1,quote:'开始打招呼。',fullyVisible:true};
  const same={page:0,from:1,to:2,quote:'接着做说明。',fullyVisible:true};
  const end={page:0,from:2,to:3,quote:'向大家道别。',fullyVisible:true};
  const {compiled}=compile([a,b,c],{a:[plan,same],b:[same,end]});
  assert.deepEqual(compiled[2].windows[0].parts.map(p=>p.quote),[plan.quote,same.quote]);
  assert.deepEqual(compiled[2].windows[1].parts.map(p=>p.quote),[same.quote,end.quote]);
  assert.deepEqual(compiled[2].windows[1].parts[0].witnesses,['a-ruby','b-ruby']);
});

test('grouped review shares an exact original pair across games and records confirmed partial windows',()=>{
  const japanese='さいしょの　あいさつです\\nみなさん　こんにちは\\rさようなら';
  const chinese='先向大家问好。\\p再见。';
  const ruby=source('ruby',japanese,chinese);
  const sapphire=source('sapphire',japanese,chinese,'sapphire');
  const variant=source('variant',japanese,'先向各位问好。\\p再别。','sapphire');
  const pair=dialogueTextPair('field_dialog',japanese,chinese);
  const plan={source:ruby.qid,spans:[[0,0,2,0,chinese.indexOf('\\p')],[0,2,3,chinese.indexOf('再'),chinese.length]]};
  const {compiled,coverage}=compile([ruby,sapphire,variant],{},{[pair]:plan});
  for(const row of compiled.slice(0,2)) {
    assert.equal(row.windows[0].parts[0].quote,'先向大家问好。');
    assert.equal(row.windows[1].parts[0].quote,'再见。');
    assert.equal(row.windows[1].confirmedPartial,true);
  }
  assert.ok(compiled[2].windows.every(window=>!window.parts.length));
  assert.equal(coverage.confirmedPartialWindows,2);
  assert.throws(()=>compile([sapphire],{},{[pair]:plan}),/Changed grouped dialogue review source/);
});

test('explicit review decisions take precedence over inferred original boundaries',()=>{
  const known=source('known','ながい　まちの　かんばん','城镇标牌');
  const row=source('review','ながい　まちの　かんばん\\cみぎに　すすんでください','城镇标牌\\p请向右走。');
  const pair=dialogueTextPair('field_dialog',row.japanese,row.chinese);
  const plan={source:row.qid,spans:[[0,0,1,0,4]],retained:[[1,0,1,'不适用于这个场景']]};
  const {compiled,coverage}=compile([known,row],{},{[pair]:plan});
  assert.equal(compiled[1].windows[1].confirmedRetained,true);
  assert.deepEqual(compiled[1].windows[1].parts,[]);
  assert.equal(coverage.confirmedRetainedWindows,1);
  assert.equal(coverage.windowsNeedingAlignment,0);
});

test('a missing game can reuse reviewed spans only from its own matching original script symbol',()=>{
  const row=source('harbor','ふねは　どこですか\\cいまは　こられません','船在哪里？\\p还不能来。');
  const candidate={id:row.candidateIds[0],qid:row.qid,game:'ruby',chinese:row.chinese,sourceFile:'Harbor/text.inc',
    sourceSymbol:'Harbor_Text_Ferry',offsetWithinSymbol:'0',evidence:'symbol_or_rev0_alias_and_exact_english_bytes'};
  const match={...candidate,id:'sapphire-original',game:'sapphire',evidence:'exact_english_bytes_candidate'};
  const wrong={...match,id:'other-scene',sourceFile:'OtherHarbor/text.inc'};
  const pair=dialogueTextPair('field_dialog',row.japanese,row.chinese);
  const review={records:{[pair]:{source:row.qid}}};
  const recovered=recoverReviewedDialogueVersions([row],[candidate,wrong,match],review);
  assert.deepEqual(recovered.map(r=>[r.game,r.candidateIds]),[['sapphire',['sapphire-original']]]);
  assert.deepEqual(recoverReviewedDialogueVersions([row],[candidate,wrong],review),[]);
  assert.deepEqual(recoverReviewedDialogueVersions([row],[candidate,{...match,chinese:'其他译文'}],review),[]);
});

test('equivalent dialogue wording needs reviewed ranges, original offsets and matching native windows',()=>{
  const jp='ようこそ　きてくれた\\cみぎに　すすんでください';
  const rows=['ruby','sapphire'].flatMap(game=>[
    source('a',jp,'欢迎你。\\p请向右走。',game),
    source('b',jp,'欢迎光临。\\p请向右走。',game),
  ]);
  const translate=rows=>{
    const records=Object.fromEntries(rows.map(r=>[dialogueTextPair('field_dialog',r.japanese,r.chinese),
      {source:r.qid,spans:[[0,0,1,0,r.chinese.indexOf('\\p')]]}]));
    return compile(rows,{},records).compiled;
  };
  const group={id:'welcome',reason:'同一句欢迎。',members:[
    {qid:'a',position:0,start:0,quote:'欢迎你。'},
    {qid:'b',position:0,start:0,quote:'欢迎光临。'},
  ]};
  const review={schemaVersion:1,groups:[group]};
  const compiled=translate(rows);
  applyDialogueAmbiguityReview(rows,compiled,review);
  assert.ok(compiled.every(r=>r.windows[0].equivalentPart.ambiguityReview==='welcome'));
  assert.ok(compiled.every(r=>!r.windows[1].equivalentPart));
  assert.throws(()=>applyDialogueAmbiguityReview(rows,translate(rows),{...review,groups:[{...group,members:[
    group.members[0],{...group.members[1],quote:'欢迎光临。\\p请向右走。'},
  ]}]}),/Unverified equivalent dialogue span/);
  const different=rows.map(r=>r.qid==='b'?{...r,japanese:r.japanese.replace('ようこそ','やっと')}:r);
  assert.throws(()=>applyDialogueAmbiguityReview(different,translate(different),review),/Different native dialogue window/);
});

test('early dialogue requires the same verified sentence in both versions and checks unregistered originals',()=>{
  const prefix='まちの　むこうで\\nきれいな　ひかりを';
  const japanese=prefix+'\\rみつけたんだ！',chinese='我在城镇那边看到了美丽的光。';
  const make=(rows,original=rows)=>{
    const review=Object.fromEntries(rows.map(r=>[r.qid,[{page:0,from:0,to:3,quote:r.chinese,requiresObservedRange:true}]]));
    const result=compile(rows,review);
    return applyEarlyDialogue(result,original);
  };
  const ruby=source('rs.script.town.normal',japanese,chinese);
  const sapphire=source(ruby.qid,japanese,chinese,'sapphire');
  assert.deepEqual(make([ruby,sapphire]).map(x=>x.reason),['approved','approved']);
  assert.deepEqual(make([ruby]).map(x=>x.reason),['both_versions_not_confirmed']);
  const variant=source('rs.script.town.different',prefix+'\\rみたことが　ない','我没看到那道光。','sapphire');
  assert.ok(make([ruby,sapphire,variant]).every(x=>x.reason==='different_or_unverified_continuation'));
  const unresolved={...variant,qid:'rs.script.town.unregistered'};
  assert.ok(make([ruby,sapphire],[ruby,sapphire,unresolved]).every(x=>x.reason==='unregistered_source_matches'));
});
