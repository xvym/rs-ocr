import {project} from './japanese_source_matcher.mjs';
import {sha256} from './corpus_common.mjs';
import {printedWindows} from './dialogue_windows.mjs';
import {reviewedBattleTemplates,reviewedFieldTemplates,reviewedUiTemplates} from './desktop_variable_review.mjs';

const shop='rs.common.strings.gOtherText_';
const battle='rs.common.battle_strings.BattleText_';
const fieldMove='rs.script.field_move_scripts.';
const lab='rs.script.LittlerootTown_ProfessorBirchsLab.LittlerootTown_ProfessorBirchsLab_Text_';
const berryTree='rs.script.berry_tree.Route102_Text_';
const route102Trainer='rs.script.trainers.Route102_Text_';
const moveTeaching=['party_recovery','party_prompt','party_short_prompt'];
const teachingSlots={STR_VAR_1:'POKEMON',STR_VAR_2:'MOVE'};
const games=['ruby','sapphire'];
const roleLimits={ITEM:16,OLD_ITEM:16,QUANTITY:3,AMOUNT:6,LEVEL:3,POKEMON:10,STARTER:5,ACTOR:18,AFFECTED_ACTOR:18,ABILITY:12,MOVE:12,POKEBLOCK:12,FIELD_MOVE:10,PC_CREATOR:5,TV_RELATIVE:2,
  DEFENDER_ACTOR:18,ACTIVE_ACTOR:18,DEFENDER_ABILITY:12,ATTACKER_ABILITY:12,AFFECTED_ABILITY:12,SECOND_POKEMON:10,
  BATTLE_STAT:8,TYPE:9,COUNT:10,TRAINER_CLASS:16,TRAINER_NAME:10,LINK_NAME:10,SECOND_LINK_NAME:10,THIRD_LINK_NAME:10,
  SIDE:5,ID_NUMBER:5,LOCATION:16,EASY_CHAT:28,NEW_TREND:28,STORY_ACTION:30,CONTEST_CATEGORY:8,CONTEST_RANK:10,
  NAME_GLYPH:1,SECOND_NAME_GLYPH:1,TOWER_PRIZE:16,PARTY_STAT:8,DECOR:16,SECOND_DECOR:16,
  BERRY_FLAVOR:10,STAT_CHANGE:12,MEASUREMENT:8,SECOND_COUNT:10,
  PLAYER:5,KUN:3,NEIGHBOR_CHILD:3,BERRY:8,BERRY_BLOOM:8,STATUS:8,PROTECTED_STAT:8};
const buffer1='[buffer1]',buffer2='[buffer2]',buffer3='[buffer3]';
const shopTemplate=(name,line,japaneseSlots,bindings,japaneseControls=[],chineseControls=[])=>
  ({qid:shop+name,line,japaneseSlots,bindings,japaneseControls,chineseControls});
const fieldTemplate=(qid,line,bindings={[buffer1]:'POKEMON'},japaneseSlots={STR_VAR_1:'POKEMON'})=>
  ({qid,line,japaneseSlots,bindings});
const battleTemplate=(name,line,bindings,japaneseSlots,japaneseControls=[],chineseControls=[])=>
  ({qid:battle+name,line,bindings,japaneseSlots,japaneseControls,chineseControls,types:['battle_message','battle_prompt']});
const abilityTemplate=(name,line,extraJp={},extraZh={})=>battleTemplate(name,line,
  {'\\v\\h10':'ACTOR','\\v\\h17':'ABILITY',...extraZh},
  {B_SCR_ACTIVE_NAME_WITH_PREFIX:'ACTOR',B_SCR_ACTIVE_ABILITY:'ABILITY',...extraJp});
const partyTemplate=(name,line,roles,controls=true,windows)=>({
  ...shopTemplate(name,line,Object.fromEntries(roles.map((role,i)=>['STR_VAR_'+(i+1),role])),
    Object.fromEntries(roles.map((role,i)=>['[buffer'+(i+1)+']',role])),
    controls?['PAUSE_UNTIL_PRESS']:[],controls?['等待按键']:[]),
  types:['party_recovery'],windows,
});
const address={PLAYER:'PLAYER',KUN:'KUN'};
const addressBindings={'[玩家]':'PLAYER','[占位符]':'KUN'};
const directionSymbols={UP_ARROW:'↑',DOWN_ARROW:'↓',LEFT_ARROW:'←',RIGHT_ARROW:'→'};
const berryMessage=(symbol,line,player=false,second)=>
  ({qid:berryTree+symbol,line,
    japaneseSlots:{STR_VAR_1:'BERRY',...(player?{PLAYER:'PLAYER'}:{}),...(second?{STR_VAR_2:second}:{})},
    bindings:{[buffer1]:'BERRY',...(player?{'[玩家]':'PLAYER'}:{}),...(second?{[buffer2]:second}:{})}});

// Slot roles are assigned per native message and never inferred from buffer indices.
const definitions=[
  ...reviewedBattleTemplates,
  ...reviewedFieldTemplates,
  ...reviewedUiTemplates,
  {qid:'rs.script.event_scripts.UnknownString_81A0E68',line:2465,
    japaneseSlots:{STR_VAR_1:'TV_RELATIVE'},bindings:{[buffer1]:'TV_RELATIVE'}},
  {qid:'rs.script.tv.gTVPokemonTodayText2',line:2781,
    windows:[{page:1,prefix:'听起来[buffer3]',predicate:'得到了\\n很好的关爱呢！'}]},
  shopTemplate('HowManyYouWant',8958,{STR_VAR_1:'ITEM'},{[buffer1]:'ITEM'}),
  {qid:shop+'ContainsMove',line:8913,japaneseSlots:{STR_VAR_1:'MOVE'},bindings:{[buffer1]:'MOVE'},
    types:['field_dialog','bag_prompt'],windows:[{page:0},{page:1}]},
  {qid:shop+'WantsToLearn',line:9014,japaneseSlots:teachingSlots,bindings:{[buffer1]:'POKEMON',[buffer2]:'MOVE'},
    types:moveTeaching,windows:[{page:0},{page:1},{page:2}]},
  {qid:shop+'LearnedMove',line:9012,japaneseSlots:teachingSlots,bindings:{[buffer1]:'POKEMON',[buffer2]:'MOVE'},types:moveTeaching},
  {qid:shop+'DidNotLearnMove2',line:9016,japaneseSlots:teachingSlots,bindings:{[buffer1]:'POKEMON',[buffer2]:'MOVE'},
    types:moveTeaching,japaneseControls:['PAUSE_UNTIL_PRESS'],chineseControls:['等待按键']},
  {qid:'rs.common.strings2.gOtherText_StopLearningMove',line:9700,japaneseSlots:{STR_VAR_2:'MOVE'},
    bindings:{[buffer2]:'MOVE'},types:moveTeaching},
  {qid:'rs.common.strings2.gOtherText_GiveUpTeachingMove',line:9704,japaneseSlots:{STR_VAR_1:'POKEMON'},
    bindings:{[buffer1]:'POKEMON'},types:moveTeaching},
  {qid:shop+'ForgetMove123_2',line:9018,japaneseSlots:teachingSlots,bindings:{[buffer1]:'POKEMON',[buffer2]:'MOVE'},types:moveTeaching,
    windows:[{page:0},{page:1},{page:2}],japaneseControls:['PAUSE 32','PAUSE 15','PLAY_SE SE_BALL_BOUNCE_1','PAUSE_UNTIL_PRESS'],
    chineseControls:['延时20','延时0F','提示音38','等待按键']},
  // party_menu.c expands these from the selected nickname and the held item(s).
  partyTemplate('WasGivenToHold',9003,['POKEMON','ITEM']),
  partyTemplate('AlreadyHolding',9004,['POKEMON','ITEM'],false,[{page:0},{page:1}]),
  partyTemplate('NotHoldingAnything',9005,['POKEMON']),
  partyTemplate('ReceivedTheThingFrom',9006,['POKEMON','ITEM']),
  partyTemplate('TakenAndReplaced',9008,['ITEM','OLD_ITEM']),
  partyTemplate('NotCompatible',9013,['POKEMON','MOVE'],true,[{page:0},{page:1}]),
  partyTemplate('AlreadyKnows',9019,['POKEMON','MOVE']),
  ...[['CuredPoisoning',9021],['CuredParalysis',9022],['WokeUp',9023],['BurnHealed',9024],['ThawedOut',9025],
    ['RegainedHealth',9027],['BecameHealthy',9028],['PPIncreased',9029],['SnapConfusion',9032],['GotOverLove',9033]]
    .map(([name,line])=>partyTemplate(name,line,['POKEMON'])),
  partyTemplate('ElevatedTo',9030,['POKEMON','LEVEL'],false),
  fieldTemplate('rs.script.event_scripts.RustboroCity_DevonCorp_2F_Text_1A1102',2477,{[buffer2]:'POKEMON'},{STR_VAR_2:'POKEMON'}),
  shopTemplate('ThatWillBe',8959,{STR_VAR_1:'ITEM',STR_VAR_2:'QUANTITY',STR_VAR_3:'AMOUNT'},
    {[buffer1]:'ITEM',[buffer2]:'QUANTITY',[buffer3]:'AMOUNT'}),
  ...['ThatWillBe2','ThatWillBe3'].map((name,index)=>shopTemplate(name,8960+index,
    {STR_VAR_1:'ITEM',STR_VAR_2:'AMOUNT'},{[buffer1]:'ITEM',[buffer2]:'AMOUNT'})),
  shopTemplate('CantBuyThat',8971,{STR_VAR_2:'ITEM'},{[buffer2]:'ITEM'},['PAUSE_UNTIL_PRESS'],['等待按键']),
  shopTemplate('HowManyToSell',8972,{STR_VAR_2:'ITEM'},{[buffer2]:'ITEM'}),
  shopTemplate('CanPay',8973,{STR_VAR_1:'AMOUNT'},{[buffer1]:'AMOUNT'}),
  shopTemplate('SoldItem',8974,{STR_VAR_1:'AMOUNT',STR_VAR_2:'ITEM'},{[buffer1]:'AMOUNT',[buffer2]:'ITEM'}),
  fieldTemplate('rs.script.surf.gText_PlayerUsedSurf',2484),
  fieldTemplate(fieldMove+'UsedCutRockSmashText',3003,{[buffer1]:'POKEMON',[buffer2]:'FIELD_MOVE'},
    {STR_VAR_1:'POKEMON',STR_VAR_2:'FIELD_MOVE'}),
  fieldTemplate(fieldMove+'UsedStrengthText',3008),
  fieldTemplate(fieldMove+'UsedWaterfallText',3013),
  fieldTemplate(fieldMove+'UsedDiveText',3016),
  battleTemplate('BallCaught1',7312,{[buffer2]:'POKEMON'},{B_COPY_VAR_2:'POKEMON'},
    ['WAIT_SE','PLAY_BGM MUS_CAUGHT'],['等待提示音','音乐0160']),
  battleTemplate('BallCaught2',7313,{[buffer2]:'POKEMON'},{B_COPY_VAR_2:'POKEMON'},
    ['WAIT_SE','PLAY_BGM MUS_CAUGHT','PAUSE 127'],['等待提示音','音乐0160','延时7F']),
  battleTemplate('GiveNickname',7314,{[buffer2]:'POKEMON'},{B_COPY_VAR_2:'POKEMON'}),
  battleTemplate('SentToPC',7315,{[buffer2]:'POKEMON','\\v\\h23':'PC_CREATOR'},
    {B_COPY_VAR_2:'POKEMON',B_PC_CREATOR_NAME:'PC_CREATOR'}),
  // The multi-hit script copies its decimal hit counter into battle text buffer 1.
  battleTemplate('HitMulti',6952,{'\\v\\h00':'QUANTITY'},{B_BUFF1:'QUANTITY'}),
  battleTemplate('GrewLevel',6929,{'\\v\\h00':'POKEMON','[玩家]':'LEVEL'},
    {B_BUFF1:'POKEMON',B_BUFF2:'LEVEL'},['WAIT_SE'],['等待提示音']),
  battleTemplate('LearnedMove',6930,{'\\v\\h00':'POKEMON','[玩家]':'MOVE'},
    {B_BUFF1:'POKEMON',B_BUFF2:'MOVE'},['WAIT_SE'],['等待提示音']),
  battleTemplate('LearnedMove2',7240,{'[LegendPokemon1]':'ACTOR','\\v\\h00':'MOVE'},
    {B_ATK_NAME_WITH_PREFIX:'ACTOR',B_BUFF1:'MOVE'}),
  ...[1,2,3,4].map(number=>({
    ...battleTemplate('ComeBackSingle'+number,7271+number,{'\\v\\h00':'POKEMON'},{B_BUFF1:'POKEMON'}),
    minimumFixed:number===2?4:6,
  })),
  ...['RestoredHealth','RestoredPP','RestoredStatus','RestoredHPLittle'].map((name,index)=>battleTemplate(name,7332+index,
    {'\\v\\h10':'ACTOR','\\v\\h13':'ITEM',...(name==='RestoredPP'?{'\\v\\h00':'MOVE'}:{})},
    {B_SCR_ACTIVE_NAME_WITH_PREFIX:'ACTOR',B_LAST_ITEM:'ITEM',...(name==='RestoredPP'?{B_BUFF1:'MOVE'}:{})})),
  ...[['MadeAsleep',6954],['Poisoned2',6959],['Burned2',6965],['Frozen2',6969],['NoEffectOn',7169]]
    .map(([name,line])=>abilityTemplate(name,line,{B_EFF_NAME_WITH_PREFIX:'AFFECTED_ACTOR'},{'\\v\\h0E':'AFFECTED_ACTOR'})),
  ...[['PreventEscape',6949],['SpeedRisen',7134],['PreventedStatLoss',7147],['WhipSandstorm',7154],
    ['SunIntensified',7155],['MadeIneffective2',7165]].map(([name,line])=>abilityTemplate(name,line)),
  abilityTemplate('BlocksOther2',7152,{B_CURRENT_MOVE:'MOVE'},{'\\v\\h11':'MOVE'}),
  abilityTemplate('PreventedLoss',7156,{B_BUFF1:'PROTECTED_STAT'},{'\\v\\h00':'PROTECTED_STAT'}),
  ...[['CuredProblem',7159],['CuredOfProblem',7168]]
    .map(([name,line])=>abilityTemplate(name,line,{B_BUFF1:'STATUS'},{'\\v\\h00':'STATUS'})),
  {qid:'rs.script.PetalburgCity.PetalburgCity_Text_164426',line:3,windows:[{page:0}]},
  {qid:'rs.script.PetalburgCity_Gym.PetalburgCity_Gym_Text_17A0EB',line:850,windows:[{page:0},{page:2}]},
  ...['NormallyAte','HappilyAte','DisdainfullyAte'].map((name,index)=>({
    qid:'rs.common.strings.gContestStatsText_'+name,line:8951+index,types:['blender_message'],
    japaneseSlots:{STR_VAR_1:'POKEMON',STR_VAR_2:'POKEBLOCK'},bindings:{[buffer1]:'POKEMON',[buffer2]:'POKEBLOCK'},
    japaneseControls:['PAUSE_UNTIL_PRESS'],chineseControls:['等待按键'],
  })),
  {qid:'rs.common.strings.gContestStatsText_WasThrownAway',line:8950,types:['field_dialog','blender_message'],
    japaneseSlots:{STR_VAR_1:'POKEBLOCK'},bindings:{[buffer1]:'POKEBLOCK'}},
  {qid:'rs.script.Route103.Route103_Text_16D65B',line:353,types:['battle_message','battle_prompt'],
    japaneseSlots:address,bindings:addressBindings},
  // Route102 trainerbattle_single / trainerbattle_rematch defeat arguments.
  ...[['1B7A2C',3271],['1B7AFD',3274],['1B7B9D',3277],['1B7C40',3280],['1B7CEC',3283]].map(([symbol,line])=>
    ({qid:route102Trainer+symbol,line,types:['battle_message','battle_prompt'],windows:[{page:0}]})),
  berryMessage('1A16FB',2493,true),
  berryMessage('1A172C',2494),
  berryMessage('1A174B',2495),
  berryMessage('1A175C',2496),
  berryMessage('1A177D',2497,false,'BERRY_BLOOM'),
  berryMessage('1A17C0',2501,false,'QUANTITY'),
  berryMessage('1A17FD',2502,true,'QUANTITY'),
  // The first page already matches the audited shared item-pocket printer.
  // Keep that original wording for the identical visible pocket message.
  {qid:berryTree+'1A181A',line:2503,windows:[{page:1}]},
  berryMessage('1A1881',2504),
  berryMessage('1A18C5',2505,true),
  berryMessage('1A18E6',2506),
  berryMessage('1A1912',2507,true),
  ...[['DepositedItems',8898,'bag_description'],['WithdrewThing',9137,'pc_item_description']].map(([name,line,type])=>
    ({qid:shop+name,line,types:[type],japaneseSlots:{STR_VAR_1:'ITEM',STR_VAR_2:'QUANTITY'},
      bindings:{[buffer1]:'ITEM',[buffer2]:'QUANTITY'}})),
  {qid:'rs.common.strings.gPCText_Cancel',line:9355,types:['pc_item_list'],windows:[{page:0}]},
  {qid:'rs.common.strings.gMenuText_GoBackToPrev',line:8877,types:['pc_item_description'],windows:[{page:0}]},
  // The Chinese moves this second sentence into the first Japanese page's
  // paragraph. The second Japanese page already has its own reviewed span.
  {qid:'rs.common.strings.gBatteryDryMessage',line:8787,types:['boot_dialog'],
    windows:[{page:0,paragraph:0,lines:[0,1]}]},
  // The corpus export kept the separate repeat response. Both JP ROMs also
  // contain the full first conversation at AXVJ 0x155D8C / AXPJ 0x155D1C.
  {qid:lab+'173B29',line:612,japanesePrefix:[
    'え？　オダマキはかせ？','はかせ　なら　フィールドワークに\\nでかけていて　いませんよ',
    '‥‥あ　フィールドワークって　いうのは',
    'じっさいに　のやまへ　でかけていって\\nけんきゅうを　すること　ですね！',
  ],windows:[0,1,2,3].map(page=>({page}))},
  {qid:'rs.script.LittlerootTown_MaysHouse_1F.LittlerootTown_MaysHouse_1F_Text_1730C2',line:597,
    japaneseSlots:{...address,STR_VAR_1:'NEIGHBOR_CHILD'},bindings:{...addressBindings,[buffer1]:'NEIGHBOR_CHILD'},
    windows:[
      {page:0},{page:2},{page:3},
      // The Japanese pages leave the subject implicit. The original Chinese
      // predicates are identifiable even without the additional subject.
      {page:4,prefix:'我家[buffer1]\\n',predicate:'特别喜欢交朋友。'},
      {page:5,prefix:'我家[buffer1]',predicate:'这会儿\\n应该在楼上吧。'},
    ]},
  {qid:lab+'173D94',line:615,japaneseSlots:{...address,STR_VAR_1:'STARTER'},
    bindings:{...addressBindings,[buffer1]:'STARTER'},
    // Page 5 is one gift announcement in both originals. Neither visible
    // window needs to supply a value or reveal the next, separate message.
    windows:[0,1,2,3,4,5,6].map(page=>({page,...(page===5?{scrollStarts:[0,1]}:{})}))},
  fieldTemplate(lab+'173EF8',616),
  {qid:'rs.script.LittlerootTown.LittlerootTown_Text_16A8FD',line:242,
    japaneseSlots:{PLAYER:'PLAYER'},bindings:{'[玩家]':'PLAYER'},windows:[{page:0}]},
  {qid:'rs.script.LittlerootTown.LittlerootTown_Text_16AB10',line:245,
    windows:[
      {page:1,scrollStarts:[0],lines:[0,2]},
      {page:1,scrollStarts:[1],lines:[2,3]},
      {page:2},{page:3},
    ]},
];

const termDefinitions=[
  ...['Spicy','Dry','Sweet','Bitter','Sour'].map((name,i)=>
    ({role:'BERRY_FLAVOR',qid:'rs.common.battle_strings.ContestStatText_Too'+name,line:7296+i})),
  ...['Sharply','Rose','Harshly','Fell'].map((name,i)=>({role:'STAT_CHANGE',qid:battle+name,line:7170+i})),
  ...[[63,262],[64,267],[65,272],[67,277],[66,287],[70,282],[179,777],[180,1047],[183,787],
    [200,847],[185,1052],[187,792],[196,827],[198,837],[186,1072]]
    .map(([id,line])=>({role:'TOWER_PRIZE',qid:'rs.common.items.gItems.'+id,line})),
  ...[['Hp2',8985],['Attack',9054],['Defense',9055],['Speed',9058],['SpAtk2',8986],['SpDef2',8987]]
    .map(([name,line])=>({role:'PARTY_STAT',qid:shop+name,line})),
  ...Array.from({length:36},(_,i)=>({role:'STORY_ACTION',
    qid:'rs.script.storyteller.gTextStoryteller_Story'+(i+1)+'Action',line:2879+3*i})),
  ...[['Foe2','あいての'],['Ally','みかたの'],['Foe3','あいては'],['Ally2','みかたは'],
    ['Foe4','あいてを'],['Ally3','みかたを']].map(([name,japanese],i)=>({role:'SIDE',qid:battle+name,line:7281+i,japanese})),
  ...[['HP','たいりょく'],['Attack','こうげきりょく'],['Defense','ぼうぎょりょく'],['Speed','すばやさ'],
    ['SpAtk','とくこう'],['SpDef','とくぼう'],['Accuracy','めいちゅうりつ'],['Evasion','かいひりつ']]
    .map(([name,japanese],index)=>({role:'BATTLE_STAT',qid:'rs.common.battle_strings.BattleStatText_'+name,line:7288+index,japanese})),
  ...[['Attack',7289,'こうげきりょく'],['Accuracy',7294,'めいちゅうりつ']].map(([name,line,japanese])=>
    ({role:'PROTECTED_STAT',qid:'rs.common.battle_strings.BattleStatText_'+name,line,japanese})),
  ...[['Sleep','ねむり'],['PoisonStatus','どく'],['Burn','やけど'],['Paralysis','まひ'],
    ['IceStatus','こおり'],['Confusion','こんらん'],['Love','メロメロ']].map(([name,japanese],i)=>
    ({role:'STATUS',qid:battle+name,line:7359+i,japanese})),
  {role:'TV_RELATIVE',japanese:'パパ',chinese:'爸爸',qid:'rs.script.LittlerootTown_BrendansHouse_1F.LittlerootTown_MaysHouse_1F_Text_1725C9',line:569},
  {role:'TV_RELATIVE',japanese:'ママ',chinese:'妈妈',qid:'rs.script.LittlerootTown.LittlerootTown_Text_16A8EE',line:241},
  {role:'PC_CREATOR',japanese:'だれかの',qid:battle+'Someone',line:7316},
  {role:'PC_CREATOR',japanese:'マユミの',qid:battle+'Lanette',line:7317},
  {role:'NEIGHBOR_CHILD',japanese:'むすめ',qid:shop+'Daughter',line:9330},
  {role:'NEIGHBOR_CHILD',japanese:'むすこ',qid:shop+'Son',line:9329},
  ...[['1A179F',2498,'とてもうつくしく'],['1A17B0',2499,'かわいく'],['1A17B7',2500,'きれいに']].map(([symbol,line,japanese])=>
    ({role:'BERRY_BLOOM',qid:berryTree+symbol,line,japanese})),
];

const jpToken=/\[([^\]]+)\]/g;
const zhToken=/\[[^\]]+\]|\\v\\h[0-9a-f]{2}/gi;
const slotMarker=/(\uE000[A-Z_]+\uE001)/;
const digest=text=>sha256(Buffer.from(text));

function findOriginal(record,game,line,candidates,index) {
  if(!record||!['both',game].includes(record.game))throw Error('Missing dynamic Japanese source');
  const valid=entry=>entry.qid===record.qid&&entry.game===game;
  const direct=[...candidates.values()].filter(entry=>valid(entry)&&!entry.sourceCandidateId&&String(entry.sourceLine)===String(line));
  if(direct.length===1)return direct[0];
  const links=index.links.filter(link=>valid(link)&&link.relation==='reviewed_correspondence'&&link.matchExtent==='record_correspondence'&&
    link.japanese===record.japanese&&link.english===record.english&&link.sourceEntryId.endsWith(':'+line));
  const entry=index.sourceEntries.find(entry=>entry.id===links[0]?.sourceEntryId);
  if(direct.length||links.length!==1||!entry||entry.game!==game||links[0].chinese!==entry.originalChinese||
    digest(entry.originalChinese)!==entry.originalChineseSha256)throw Error('Missing unique dynamic source '+record.qid+':'+game+':'+line);
  const {id:correspondenceId,chinese}=links[0];
  return {...entry,id:'desktop-correspondence:'+correspondenceId,qid:record.qid,game,chinese,correspondenceId};
}

function quoteCandidate(candidates,original,quote,from) {
  if(from<0||!quote||original.chinese.slice(from,from+quote.length)!==quote)throw Error('Invalid dynamic quote '+original.id);
  const id='desktop-dynamic:'+original.id+':'+from+':'+quote.length;
  const entry={...original,id,quote,span:[from,from+quote.length],sourceCandidateId:original.id,
    sourceEvidence:original.evidence,evidence:'reviewed_original_dynamic_printing'};
  candidates.set(id,entry);
  return id;
}

function nativePages(text,control) {
  let start=0;
  return text.split(control).flatMap(quote=>{
    const from=start;
    start+=quote.length+control.length;
    return quote?[{quote,from}]:[];
  });
}

function reviewedWindows(record,original,windows,japanesePrefix=[]) {
  const japanese=[...japanesePrefix,record.japanese].join('\\c');
  const jpPages=nativePages(japanese,'\\c'),zhPages=nativePages(original.chinese,'\\p');
  return windows.flatMap(({page,paragraph=page,lastParagraph=paragraph,scrollStarts,lines,prefix,predicate})=>{
    const native=jpPages[page]?.quote,chinese=zhPages[paragraph];
    if(!native||!chinese||/\\r/.test(native)!==!!scrollStarts)throw Error('Changed reviewed window '+record.qid+':'+page);
    const prints=scrollStarts?printedWindows(native,text=>({value:text})).filter(window=>scrollStarts.includes(window.start)):
      [{lines:native.split('\\n')}];
    if(!prints.length||scrollStarts&&prints.length!==scrollStarts.length)throw Error('Changed native scroll '+record.qid+':'+page);
    if(lastParagraph!==paragraph) {
      const last=zhPages[lastParagraph];
      if(!last||lastParagraph<paragraph||lines||scrollStarts||prefix!==undefined||predicate!==undefined)
        throw Error('Changed reviewed paragraph range '+record.qid+':'+page);
      return [{jp:native,quote:original.chinese.slice(chinese.from,last.from+last.quote.length),from:chinese.from,reviewed:true}];
    }
    if(prefix!==undefined||predicate!==undefined) {
      // Exact checked suffix of the selected original paragraph, never a runtime trim.
      if(!prefix||!predicate||lines||scrollStarts||chinese.quote!==prefix+predicate||/\[/.test(native))
        throw Error('Changed reviewed predicate '+record.qid+':'+page);
      return [{jp:native,quote:predicate,from:chinese.from+prefix.length}];
    }
    const rows=nativePages(chinese.quote, '\\l').flatMap(({quote,from})=>
      nativePages(quote,'\\n').map((row)=>({...row,from:from+row.from})));
    const start=lines?rows[lines[0]]?.from:0;
    const last=lines?rows[lines[1]-1]:null;
    if(lines&&(start===undefined||!last||lines[0]>=lines[1]))throw Error('Changed reviewed Chinese rows '+record.qid+':'+page);
    const end=last?last.from+last.quote.length:chinese.quote.length;
    const quote=chinese.quote.slice(start,end);
    return prints.map(window=>({jp:window.lines.join('\\n'),quote,from:chinese.from+start,reviewed:true}));
  });
}

function compilePrintedWindows(records,candidates,index,game) {
  const prefix='rs.common.strings.';
  function source(symbol,line) {
    const record=records.get(prefix+symbol),original=findOriginal(record,game,line,candidates,index);
    if(!record.japanese||!original.chinese||/[\[\]\\\r\n]/.test(record.japanese+original.chinese))
      throw Error('Changed native print fragment '+record.qid);
    return {qid:record.qid,japanese:record.japanese,chinese:original.chinese,
      id:quoteCandidate(candidates,original,original.chinese,0)};
  }
  function window(type,japanese,chinese=japanese) {
    const lines=japanese.map(part=>part.japanese);
    return {qid:japanese[0].qid,game,types:[type],candidateIds:chinese.map(part=>part.id),
      matchText:lines.join('\n'),matchLines:lines.map(line=>project(line,{display:true}).key),
      outputText:chinese.map(part=>part.chinese).join('\n'),mode:'whole_static_record'};
  }

  // ItemListMenu_InitDescription prints ReturnTo and a destination from
  // gUnknown_0840E740. Japanese prints the destination first, RSC prints it second.
  const action=source('gOtherText_ReturnTo',8890);
  const bag=['TheField3','TheBattle','ThePokeList','TheShop','TheField','TheField2','ThePC'].map((symbol,i)=>{
    const dest=source('OtherText_'+symbol,8883+i);
    return window('bag_description',[dest,action],[action,dest]);
  });
  // EasyChatPrompt pairs in easy_chat_1.c. The bottom window has the
  // same native geometry as the small recovery message window.
  const prompts=new Map([
    'MakeProfilePage1','MakeProfilePage2','MakeMessagePage1','MakeMessagePage2','DescribeFeelingsPage1',
    'DescribeFeelingsPage2','WithFourPhrases','CombineNinePhrasesPage1','CombineNinePhrasesPage2',
    'ImproveBardSongPage1','ImproveBardSongPage2','YourProfile','YourFeelingBattle','SetWinMessage','SetLossMessage',
    'TheAnswer','MailMessage','MailSalutation','NewSong','CombineTwoPhrasesPage1','CombineTwoPhrasesPage2',
    'ConfirmTrendyPage1','ConfirmTrendyPage2','HipsterPage1','HipsterPage2',
  ].map((symbol,i)=>[symbol,source('OtherText_'+symbol,9448+i)]));
  const promptPairs=[
    ...['MakeProfile','MakeMessage','CombineNinePhrases','DescribeFeelings','ImproveBardSong','CombineTwoPhrases','Hipster']
      .map(name=>[name+'Page1',name+'Page2']),
    ...['YourProfile','YourFeelingBattle','SetWinMessage','SetLossMessage','MailMessage','MailSalutation','NewSong',
      'TheAnswer','ConfirmTrendyPage1'].map(name=>[name,'ConfirmTrendyPage2']),
    ['WithFourPhrases','CombineNinePhrasesPage2'],
  ];
  return [...bag,...promptPairs.map(pair=>window('party_recovery',pair.map(name=>prompts.get(name))))];
}

export function compileDynamicTemplates(originalRecords,candidates,index) {
  const records=new Map(originalRecords.map(record=>[record.qid,record]));
  const rows=[],terms=[],scrollDialogue=[];
  for(const game of games) {
    rows.push(...compilePrintedWindows(records,candidates,index,game));
    const paralysis=abilityTemplate('Paralyzed2',6975,{B_EFF_NAME_WITH_PREFIX:'AFFECTED_ACTOR'},{'\\v\\h0E':'AFFECTED_ACTOR'});
    const paralysisRecord=records.get(paralysis.qid);
    const paralysisOriginal=findOriginal(paralysisRecord,game,paralysis.line,candidates,index);
    const paralysisWindows=printedWindows(paralysisRecord.japanese,raw=>({value:raw.replace(jpToken,(_,key)=>{
      const slot=paralysis.japaneseSlots[key];
      if(!slot)throw Error('Unverified paralysis slot '+key);
      return '\uE000'+slot+'\uE001';
    })}));
    const paralysisQuote=paralysisOriginal.chinese;
    if(paralysisWindows.length!==2||paralysisWindows[1].start!==1||
        [...paralysisQuote.matchAll(zhToken)].some(([key])=>!paralysis.bindings[key])||
        !Object.keys(paralysis.bindings).every(key=>paralysisQuote.includes(key)))
      throw Error('Changed paralysis print boundaries');
    paralysisWindows[0].parts=[];
    paralysisWindows[0].waitingForScroll=true;
    paralysisWindows[0].standalone=true;
    paralysisWindows[1].parts=[{from:0,to:2,start:0,end:paralysisQuote.length,quote:paralysisQuote,
      output:paralysisQuote,requiresObservedFrom:0,earlierSlots:['AFFECTED_ACTOR'],evidence:'reviewed_original_dialogue_span'}];
    scrollDialogue.push({qid:paralysis.qid,game,type:'battle_message',candidateIds:[paralysisOriginal.id],
      bindings:paralysis.bindings,windows:paralysisWindows});
    for(const {role,qid,line,japanese:reviewedJapanese,chinese} of termDefinitions) {
      const record=records.get(qid),original=findOriginal(record,game,line,candidates,index);
      const japanese=reviewedJapanese??record.japanese;
      const value=chinese??original.chinese;
      const from=original.chinese.indexOf(value);
      if(!record.japanese.includes(japanese)||original.chinese.indexOf(value,from+1)>=0||/[\[\]\\\r\n]/.test(value))
        throw Error('Changed native slot term '+qid);
      terms.push({role,qid,game,japanese,chinese:value,candidateIds:[quoteCandidate(candidates,original,value,from)]});
    }
    // statbuffchange prints either the plain direction or a modifier plus it.
    const statChange=symbol=>terms.find(term=>term.game===game&&term.role==='STAT_CHANGE'&&term.qid===battle+symbol);
    for(const [modifier,direction] of [['Sharply','Rose'],['Harshly','Fell']]) {
      const first=statChange(modifier),second=statChange(direction);
      terms.push({role:'STAT_CHANGE',qid:second.qid,game,japanese:first.japanese+second.japanese,
        chinese:first.chinese+second.chinese,candidateIds:[...first.candidateIds,...second.candidateIds]});
    }
    for(const {qid,line,japaneseSlots={},bindings={},japaneseControls=[],chineseControls=[],types=['field_dialog'],
      windows,japanesePrefix,unrenderedSlots=[],boundedSignature=false,distinctSpeciesPair=false,
      slotChoices={},minimumFixed=6} of definitions) {
      const record=records.get(qid),original=findOriginal(record,game,line,candidates,index);
      const japanese=nativePages(record.japanese,'\\c'),chinese=nativePages(original.chinese,'\\p');
      if(!windows&&japanese.length!==chinese.length)throw Error('Changed dynamic page alignment '+qid);
      const pages=windows?reviewedWindows(record,original,windows,japanesePrefix):
        japanese.map(({quote:jp},page)=>({jp,...chinese[page]}));
      for(const {jp,quote,from,reviewed} of pages) {
        const expanded=jp.replace(jpToken,(_,id)=>{
          if(japaneseControls.includes(id))return '';
          if(!Object.hasOwn(japaneseSlots,id))throw Error('Unknown Japanese dynamic field '+qid+':'+id);
          return '\uE000'+japaneseSlots[id]+'\uE001';
        });
        const lines=expanded.split(/\\[nr]/);
        const tokens=lines.flatMap((line,index)=>[
          ...(index?[{lineBreak:true}]:[]),
          ...project(line,{display:true}).key.split(slotMarker).filter(Boolean).map(text=>{
            if(!text.startsWith('\uE000')) {
              if(/[\[\]\\]/.test(text))throw Error('Unknown dynamic Japanese printing control '+qid);
              return {literal:text};
            }
            const slot=text.slice(1,-1);
            const choices=slotChoices[slot]?.map(choice=>project(choice,{display:true}).key)??
              (slot==='FIELD_MOVE'?['いあいぎり','いわくだき']:slot==='KUN'?['くん','ちゃん']:
              slot==='STARTER'?['キモリ','アチャモ','ミズゴロウ']:
              terms.filter(t=>t.role===slot&&t.game===game&&(slot!=='STAT_CHANGE'||/[！!]$/.test(t.japanese)))
                .map(t=>project(t.japanese,{display:true}).key));
            return {slot,singleLine:true,maxCharacters:roleLimits[slot],...(choices.length?{choices}:{})};
          }),
        ]);
        const used={};
        const outputText=quote.replace(zhToken,(token,at)=>{
          if(chineseControls.includes(token.slice(1,-1)))return '';
          // D2 changes the printing mode for the following player-placeholder
          // byte. Together these bytes print the move; they are one slot.
          if(qid===battle+'LearnedMove'&&token==='\\v\\hD2'&&quote.startsWith('[玩家]',at+token.length))return '';
          if(!Object.hasOwn(bindings,token))throw Error('Unknown Chinese dynamic field '+qid+':'+token);
          used[token]=bindings[token];
          return token;
        });
        const withoutSlots=outputText.replace(zhToken,'').replace(/\\[nlp]/g,'');
        const captured=[...new Set(tokens.flatMap(token=>token.slot?[token.slot]:[]))];
        const bound=new Set(Object.values(used));
        const visibleOnly=captured.filter(slot=>!bound.has(slot)&&unrenderedSlots.includes(slot));
        if(/[\[\]\\]/.test(withoutSlots)||captured.length!==bound.size+visibleOnly.length||
            captured.some(slot=>!bound.has(slot)&&!unrenderedSlots.includes(slot)))throw Error('Changed dynamic slot alignment '+qid);
        const candidateIds=[quoteCandidate(candidates,original,quote,from)];
        if(captured.length) {
          const fixed=tokens.reduce((count,token)=>count+(token.literal?.length??
            (boundedSignature&&token.choices?Math.min(...token.choices.map(choice=>choice.length)):0)),0);
          if(fixed<minimumFixed||lines.some(text=>!text.trim()))throw Error('Weak dynamic source signature '+qid);
          rows.push({qid,game,types,candidateIds,outputText,mode:'named_template',tokens,fixed,bindings:used,
            context:{dynamicLineCount:lines.length,...(visibleOnly.length?{unrenderedSlots:visibleOnly}:{}),
              ...(distinctSpeciesPair?{distinctSpeciesPair:true}:{})}});
        } else {
          const matchText=lines.join('\n');
          if(!matchText||/[\[\]\\]/.test(matchText)||!outputText)throw Error('Invalid static page '+qid);
          const overlaps=originalRecords.filter(r=>r.qid!==qid&&['both',game].includes(r.game)&&
            nativePages(r.japanese,'\\c').some(({quote})=>project(quote.replace(/\\[nr]/g,'\n'),{display:true}).key===
              project(matchText,{display:true}).key));
          if(overlaps.length&&!reviewed)throw Error('Ambiguous standalone dynamic page '+qid);
          rows.push({qid,game,types,candidateIds,matchText,matchLines:lines.map(text=>project(text,{display:true}).key),
            outputText:outputText.replace(/\\[nl]/g,'\n'),mode:'whole_static_record'});
        }
      }
    }
  }
  // Literal direction controls are native sign ink. Register whole static
  // records with verified source symbols and the same arrows in the RSC quote.
  const originalCandidates=[...candidates.values()];
  for(const record of originalRecords) {
    if(!record.qid.startsWith('rs.script.')||!Object.keys(directionSymbols).some(token=>record.japanese.includes('['+token+']')))continue;
    const matchText=record.japanese.replace(jpToken,(raw,token)=>directionSymbols[token]??raw).replaceAll('\\n','\n');
    if(/[\[\]\\]/.test(matchText))continue;
    const arrows=text=>[...text].filter(ch=>Object.values(directionSymbols).includes(ch)).sort().join('');
    for(const game of games) {
      const sources=originalCandidates.filter(c=>c.qid===record.qid&&c.game===game&&
        c.evidence==='symbol_or_rev0_alias_and_exact_english_bytes');
      if(sources.length!==1)continue;
      const [original]=sources,quote=original.chinese;
      const outputText=quote.replaceAll('\\n','\n');
      if(/[\[\]\\]/.test(outputText)||arrows(matchText)!==arrows(outputText))continue;
      rows.push({qid:record.qid,game,types:['field_dialog'],candidateIds:[quoteCandidate(candidates,original,quote,0)],
        matchText,matchLines:matchText.split('\n').map(line=>project(line,{display:true}).key),outputText,mode:'whole_static_record'});
    }
  }
  return {rows,terms,scrollDialogue};
}
