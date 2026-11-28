import fs from 'node:fs';
import path from 'node:path';
import {hex,parseCsv,parseRsc,sha256} from './corpus_common.mjs';
import {project} from './japanese_source_matcher.mjs';
import {sourcePrint} from './source_records.mjs';

const moveNames='rs.common.move_names.gMoveNames.';
const moveDescriptions='rs.common.move_descriptions.MoveDescription_';
const mapNames='rs.common.region_map_entries.sMapName_';
const asMoveIdentifier=text=>text.toUpperCase().replace(/[^A-Z0-9]/g,'');

function compileItemAndBlenderFields(csv,candidates) {
  const strings='rs.common.strings.OtherText_';
  const itemScript='rs.script.obtain_item.';
  const prompt='rs.common.strings2.gOtherText_BlendAnotherBerryPrompt';
  // The obtain_item script fills variable 2 with the item name and variable 3
  // with the pocket label.
  const targets=[
    {qid:itemScript+'Text_ObtainedTheItem',slots:{'[buffer2]':'ITEM'},lineCount:1,entry:'2446',
      japanese:'[STR_VAR_2]を　てにいれた！'},
    {qid:itemScript+'Text_PutItemInPocket',slots:{'[玩家]':'PLAYER','[buffer2]':'ITEM','[BUFFER3]':'POCKET'},lineCount:2,entry:'2448',
      japanese:'[PLAYER]は　[STR_VAR_2]を\\n[STR_VAR_3]ポケットに　しまった！'},
    {qid:itemScript+'Text_FoundOneItem',slots:{'[玩家]':'PLAYER','[buffer2]':'ITEM'},lineCount:2,entry:'2449',
      japanese:'[PLAYER]は　[STR_VAR_2]を\\nみつけた！'},
  ];
  const staticTargets=[
    {qid:prompt,type:'blender_message',kind:'blender_prompt',entry:'9776'},
    ...['blender_choice','field_dialog_choice','battle_choice','shop_choice','block_choice','condition_choice'].flatMap(type=>[
      {qid:strings+'Yes',type,kind:type,entry:'9209'},
      {qid:strings+'No',type,kind:type,entry:'9210'},
    ]),
  ];
  const rows=[],itemPockets=[];
  function audited(qid,game,entry) {
    const originals=csv.filter(row=>row.qid===qid&&row.game===game);
    const source=originals[0],stored=candidates.get(source?.id);
    if(originals.length!==1||!stored||stored.qid!==qid||stored.game!==game||stored.chinese!==source.chinese||source.sourceLine!==entry)
      throw Error('Missing audited acquisition or blender source '+qid+':'+game);
    return {qid,game,japanese:source.japanese,chinese:source.chinese,candidateIds:[source.id]};
  }
  for(const game of ['ruby','sapphire']) {
    for(const {qid,entry,japanese,slots,lineCount} of targets) {
      const source=audited(qid,game,entry);
      const actualSlots=source.chinese.match(/\[[^\]]+\]/g)||[];
      if(source.japanese!==japanese||actualSlots.length!==Object.keys(slots).length||Object.keys(slots).some(slot=>!actualSlots.includes(slot)))
        throw Error('Changed acquisition contract '+qid);
      const matchText=source.japanese.replace(/\[(PLAYER|STR_VAR_2|STR_VAR_3)\]/g,(_,name)=>
        '\uE000'+({PLAYER:'PLAYER',STR_VAR_2:'ITEM',STR_VAR_3:'POCKET'})[name]+'\uE001').replaceAll('\\n','\n');
      const tokens=project(matchText,{display:true}).key.split(/(\uE000[^\uE001]+\uE001)/).filter(Boolean).map(value=>
        value.startsWith('\uE000')?{slot:value.slice(1,-1),singleLine:true,maxCharacters:value.includes('PLAYER')?5:16}:{literal:value});
      const fixed=tokens.reduce((sum,token)=>sum+(token.literal?.length??0),0);
      rows.push({...source,types:['field_dialog'],kind:'dialogue',mode:'named_template',tokens,fixed,bindings:slots,
        outputText:source.chinese.replaceAll('\\n','\n'),context:{acquisitionLineCount:lineCount}});
    }
    for(const [index,name] of ['Items','KeyItems','Balls','TMsHMs','Berries'].entries()) {
      const source=audited(strings+name,game,String(9313+index));
      itemPockets.push(source);
    }
    for(const {qid,type,kind,entry} of staticTargets) {
      const source=audited(qid,game,entry);
      const jp=sourcePrint(source.japanese,'jp'),zh=sourcePrint(source.chinese,'zh');
      if(jp.reason||zh.reason||jp.slots.length||zh.slots.length)throw Error('Changed original blender source '+qid);
      rows.push({...source,types:[type],kind,mode:'whole_static_record',matchText:jp.value.trim(),outputText:zh.value});
    }
  }
  return {rows,itemPockets};
}

function compileContestAndPokeblock(sourceRecords,lexicon,candidates) {
  const contest='rs.common.contest.',strings='rs.common.strings.';
  const groups=[
    {type:'summary_contest_moves',kind:'contest_category',source:new Set(['Coolness','Beauty2','Cuteness','Smartness','Toughness'].map(name=>contest+'ContestString_'+name))},
    {type:'summary_contest_description',kind:'contest_description',prefix:contest+'ContestString_Desc'},
    {type:'summary_contest_effect',kind:'contest_effect_label',source:new Set([strings+'gOtherText_Appeal2',strings+'gOtherText_Jam2'])},
    {type:'block_list',kind:'pokeblock_list',source:new Set([strings+'gContestStatsText_StowCase']),namePattern:/^rs\.common\.strings\.ContestStatsText_[A-Za-z]+PokeBlock$/},
    {type:'block_flavors',kind:'pokeblock_flavor',source:new Set(['Spicy','Bitter','Dry','Sour','Sweet'].map(name=>strings+'gContestStatsText_'+name))},
  ];
  const records=[];
  for(const {type,kind,source,prefix,namePattern} of groups) {
    const rows=sourceRecords.filter(row=>row.mode==='whole_static_record'&&
        (source?.has(row.qid)||prefix&&row.qid.startsWith(prefix)||namePattern?.test(row.qid)));
    for(const game of ['ruby','sapphire']) {
      const available=new Set(rows.filter(row=>row.game===game).map(row=>row.qid));
      if(!available.size||[...(source??[])].some(qid=>!available.has(qid)))throw Error('Missing '+type+' original source for '+game);
    }
    for(const row of rows)records.push({...row,kind,types:[type]});
  }

  // These tile labels reuse complete phrases already present in the original
  // RSC text. The source record and exact character span remain in the citation.
  const labels=[
    {types:['summary_battle_moves','summary_contest_moves'],kind:'learned_moves_label',japanese:'おぼえているわざ',
      qid:moveDescriptions+'Assist',quote:'已学会的招式',japaneseQid:moveDescriptions+'Conversion'},
    {types:['summary_contest_effect'],kind:'contest_effect_label',japanese:'こうか',
      qid:contest+'ContestString_AppealWoreOff2',quote:'效果'},
    {types:['block_flavors'],kind:'pokeblock_flavor',japanese:'なめらかさ',
      qid:'rs.common.strings2.gOtherText_BlockFeelIs',quote:'细腻度'},
  ];
  for(const {types,kind,japanese,qid,quote,japaneseQid=qid} of labels)for(const game of ['ruby','sapphire']) {
    const source=sourceRecords.find(row=>row.qid===qid&&row.game===game);
    const japaneseEvidence=sourceRecords.find(row=>row.qid===japaneseQid&&row.game===game);
    if(!source||source.mode!=='whole_static_record'||!source.candidateIds.length||
        !japaneseEvidence||!project(japaneseEvidence.matchText).key.includes(project(japanese).key))
      throw Error('Missing original tile label evidence '+qid+':'+game);
    const candidateIds=source.candidateIds.map(id=>{
      const original=candidates.get(id);
      const start=original?.chinese.indexOf(quote)??-1;
      if(start<0||original.chinese.indexOf(quote,start+1)>=0||original.chinese!==source.chinese)throw Error('Changed original tile label '+id);
      const citedId='desktop-label:'+kind+':'+id;
      candidates.set(citedId,{...original,id:citedId,sourceCandidateId:id,japaneseSourceQid:japaneseQid,
        quote,span:[start,start+quote.length],evidence:'reviewed_original_label_span'});
      return citedId;
    });
    records.push({qid,game,kind,types,candidateIds,matchText:japanese,outputText:quote,mode:'whole_static_record'});
  }

  for(const row of lexicon.filter(row=>row.qid==='rs.common.items.gItems.273')) {
    records.push({qid:row.qid,game:row.game,kind:'pokeblock_title',types:['block_title'],candidateIds:row.candidateIds,
      matchText:row.japanese,outputText:row.chinese,mode:'whole_static_record'});
  }
  return records;
}

function compileNativePrintedFields(root,sourceRecords,candidates,lexicon) {
  const strings='rs.common.strings.', strings2='rs.common.strings2.';
  const manifest=JSON.parse(fs.readFileSync(path.join(root,'corpus/sources.json'),'utf8'));
  const rows=[];
  for(const [game,side] of [['ruby',0],['sapphire',1]]) {
    function staticPart(qid) {
      const part=sourceRecords.find(row=>row.qid===qid&&row.game===game&&row.mode==='whole_static_record');
      if(!part)throw Error('Missing native printed field '+qid+':'+game);
      return part;
    }
    const input=manifest.sources.find(source=>source.id==='upstream-'+(5+side));
    const bytes=fs.readFileSync(path.join(root,input.local));
    if(sha256(bytes)!==input.sha256)throw Error('Changed native printed text source '+game);
    const entries=parseRsc(bytes.toString('utf8'));
    function originalPart(qid,line,address) {
      const part=entries[line-1];
      if(part.address!==address||!part.chinese||/[\[\]\\\r\n]/.test(part.chinese))
        throw Error('Changed native printed field '+qid+':'+game);
      const id='desktop-native:'+input.id+':'+line;
      candidates.set(id,{id,qid,game,sourceId:input.id,sourceLine:String(line),address:hex(address),
        chinese:part.chinese,evidence:'reviewed_native_print_fragment'});
      return {qid,outputText:part.chinese,candidateIds:[id]};
    }
    function literal(part,type,matchText=part.matchText,outputText=part.outputText) {
      rows.push({qid:part.qid,game,types:[type],kind:type,matchText,outputText,candidateIds:part.candidateIds,mode:'whole_static_record'});
    }
    function template(type,parts,pattern,outputText,bindings) {
      const tokens=pattern.map(text=>text==='\n'?{lineBreak:true}:
        Object.values(bindings).includes(text)?{slot:text,singleLine:true,maxCharacters:text.endsWith('_VALUE')?3:12}:
        {literal:project(text,{display:true}).key});
      const fixed=tokens.reduce((sum,token)=>sum+(token.literal?.length??0),0);
      rows.push({qid:parts[0].qid,game,types:[type],kind:type,tokens,fixed,outputText,bindings,
        context:{dynamicLineCount:1+tokens.filter(token=>token.lineBreak).length},mode:'named_template',
        candidateIds:parts.flatMap(part=>part.candidateIds)});
    }

    // The result window prints the block name, success fragment, and the
    // level and feel fragments with their observed numeric values.
    const made=originalPart(strings2+'gOtherText_PokeBlockMade',9772,[0x42D37D,0x42D3DD][side]);
    const level=staticPart(strings2+'gOtherText_BlockLevelIs'),feel=staticPart(strings2+'gOtherText_BlockFeelIs');
    template('blender_message',[made,level,feel],
      ['POKEBLOCK','ができた！','\n','レベル','BLOCK_VALUE','で なめらかさは','FEEL_VALUE','だ'],
      '[block]'+made.outputText+'\\n'+level.outputText+'[level]'+feel.outputText+'[feel]',
      {'[block]':'POKEBLOCK','[level]':'BLOCK_VALUE','[feel]':'FEEL_VALUE'});

    const feed=originalPart(strings+'gOtherText_GetsAPokeBlock',9514,[0x411599,0x4115F9][side]);
    template('condition_message',[feed],['POKEMON','に ポロックを あげますか？'],'[pokemon]'+feed.outputText,{'[pokemon]':'POKEMON'});
    const improved=staticPart(strings+'gOtherText_WasEnhanced');
    template('condition_message',[improved],['CONTEST_STAT',improved.matchText],'[stat]'+improved.outputText,{'[stat]':'CONTEST_STAT'});
    for(const symbol of ['Coolness','Beauty','Cuteness','Smartness','Toughness']) {
      const part=staticPart(strings+'OtherText_'+symbol);
      literal(part,'condition_graph');
      lexicon.push({qid:part.qid,game,kind:'contest_stat',japanese:part.matchText,chinese:part.outputText,candidateIds:part.candidateIds});
    }
    literal(staticPart(strings+'gContestStatsText_Feel'),'condition_graph','FEEL');
    literal(staticPart(strings+'gOtherText_NothingChanged'),'condition_message');
    literal(staticPart(strings+'gOtherText_Nature2'),'condition_hint','せいかく/');
    // The original navigation text supplies the exact condition caption.
    const condition=[...candidates.values()].find(c=>c.qid===strings+'PCText_ReturnToCondition'&&c.game===game&&c.sourceLine==='9438');
    if(!condition||!condition.chinese.includes('状态菜单'))throw Error('Changed condition caption source '+game);
    const start=condition.chinese.indexOf('状态菜单'), id='desktop-label:condition:'+condition.id;
    candidates.set(id,{...condition,id,quote:'状态',span:[start,start+2],sourceCandidateId:condition.id});
    literal({qid:condition.qid,candidateIds:[id]},'condition_title','コンディション','状态');
    for(const symbol of ['gOtherText_Profile','OtherText_Confirm','gOtherText_CancelNoTerminator'])
      literal(staticPart(strings+symbol),'profile_editor');
    literal(originalPart(strings+'gOtherText_Poke',8855,[0x40E5E9,0x40E648][side]),'profile_editor','ポケモン');
    literal(originalPart('rs.common.easy_chat_group_name_strings.gEasyChatGroupName_Trainer',9619,
      [0x42C7F7,0x42C857][side]),'profile_editor','トレーナー');
    const deleteText=[...candidates.values()].find(c=>c.qid===strings+'gOtherText_TextNoDelete'&&c.game===game&&c.sourceLine==='9479');
    const word='删除全部文本', offset=deleteText?.chinese.indexOf(word)??-1;
    if(offset<0)throw Error('Changed profile clear action '+game);
    const clearId='desktop-label:profile-clear:'+deleteText.id;
    candidates.set(clearId,{...deleteText,id:clearId,quote:word,span:[offset,offset+word.length],sourceCandidateId:deleteText.id});
    literal({qid:deleteText.qid,candidateIds:[clearId]},'profile_editor','ぜんぶけす',word);
    for(const row of sourceRecords)if(row.qid.startsWith('rs.common.berry.sBerryDescriptionPart')&&
        row.game===game&&row.mode==='whole_static_record')literal(row,'berry_tag_description');
  }
  for(const row of sourceRecords)if(row.mode==='whole_static_record'&&
      (row.qid.startsWith('rs.common.easy_chat_group_')||row.qid.endsWith('gEasyChatWord_Trainer')))
    rows.push({...row,types:['profile_editor'],kind:'profile_editor'});
  return rows;
}

export function compileDesktopFields(root,pack,visible,correspondenceIndex,versionLocations=[]) {
  const candidates=new Map(pack.candidates.map(candidate=>[candidate.id,candidate]));
  const sourceRecords=pack.sourceRecords.map(row=>({...row}));
  const lexicon=[...pack.lexicon];

  // Exact identifier join between audited move names and RSC description symbols.
  // A collision or symbol spelling difference leaves the description unbound.
  const csv=fs.readFileSync(path.join(root,'outputs/runtime-csv/candidates.csv'),'utf8').replaceAll('\r\n','\n');
  if(sha256(Buffer.from(csv))!=='3e2aa7f583de284a7b00b98e5668c1f1733f5206cb95f7f8c4e4619ac9e98269')throw Error('Changed move name evidence');
  const checkedCsv=parseCsv(csv),names=new Map();
  for(const row of checkedCsv) {
    if(/^rs\.common\.trainers\.gTrainers\.\d+$/.test(row.qid)&&row.kind==='rsc_address'&&
        /^gTrainers\[\d+\]\+4$/.test(row.sourceSymbol)&&row.japanese&&!/[[\]\\\r\n]/.test(row.chinese)) {
      const original=candidates.get(row.id);
      if(original?.qid===row.qid&&original.game===row.game&&original.chinese===row.chinese)
        lexicon.push({id:row.id,qid:row.qid,game:row.game,japanese:row.japanese,chinese:row.chinese,kind:'trainer_name',candidateIds:[row.id]});
    }
    if(row.kind!=='move'||!row.qid.startsWith(moveNames)||!row.english)continue;
    const original=candidates.get(row.id);
    if(!original||original.qid!==row.qid||original.game!==row.game||original.chinese!==row.chinese)throw Error('Changed move candidate '+row.id);
    const key=row.game+':'+asMoveIdentifier(row.english);
    if(!names.has(key))names.set(key,new Set());
    names.get(key).add(row.qid);
  }

  const uiFields=new Map([
    ['rs.common.strings.gOtherText_Exit','summary_return'],
    ['rs.common.strings.OtherText_Info2','summary_label'],
  ]);
  for(const row of sourceRecords) {
    if(row.qid.startsWith('rs.common.easy_chat_group_')&&row.mode==='whole_static_record'&&
        !/[\r\n\[\]\\]/.test(row.outputText))
      lexicon.push({qid:row.qid,game:row.game,kind:'easy_chat',japanese:row.japanese,chinese:row.outputText,candidateIds:row.candidateIds});
    if(row.qid.startsWith('rs.common.decoration.gDecorations.')&&row.mode==='whole_static_record'&&
        !/[\r\n\[\]\\]/.test(row.outputText))
      lexicon.push({qid:row.qid,game:row.game,kind:'decoration',japanese:row.japanese,chinese:row.outputText,candidateIds:row.candidateIds});
    if(row.qid.startsWith(mapNames)&&row.mode==='whole_static_record'&&!/[\r\n\[\]\\]/.test(row.outputText))
      lexicon.push({qid:row.qid,game:row.game,kind:'location',japanese:row.japanese,chinese:row.outputText,candidateIds:row.candidateIds});
    if(row.kind==='move_description'&&row.qid.startsWith(moveDescriptions)) {
      const ids=names.get(row.game+':'+asMoveIdentifier(row.qid.slice(moveDescriptions.length)));
      if(ids?.size===1&&row.candidateIds.every(id=>candidates.get(id)?.sourceSymbol===row.qid.split('.').at(-1)))row.context={moveQid:[...ids][0]};
    }
    const field=uiFields.get(row.qid);
    if(field&&row.kind==='ui')lexicon.push({id:row.id,qid:row.qid,game:row.game,kind:field,japanese:row.japanese,chinese:row.outputText,candidateIds:row.candidateIds});
  }

  // The indexed correspondence is a complete typed item name. The placeholder
  // and letter tiles denote the same English name in the two original sources.
  const itemQid='rs.common.items.gItems.273';
  const itemSource=correspondenceIndex.sourceEntries.find(entry=>entry.id==='corpus-9:5172');
  for(const game of ['ruby','sapphire']) {
    const link=correspondenceIndex.links.find(entry=>entry.qid===itemQid&&entry.game===game&&entry.sourceEntryId===itemSource?.id);
    if(!link||link.relation!=='reviewed_correspondence'||link.matchExtent!=='record_correspondence'||link.english!=='[POKEBLOCK] CASE'||
      itemSource.english.replace(/[\[\]]/g,'').toUpperCase()!=='POKEBLOCK CASE'||link.chinese!==itemSource.originalChinese||
      sha256(Buffer.from(link.chinese))!==itemSource.originalChineseSha256)throw Error('Changed reviewed item correspondence');
    const id='desktop-item:'+link.id;
    candidates.set(id,{...itemSource,id,qid:itemQid,game,chinese:link.chinese,kind:'item',evidence:'reviewed_complete_typed_original_name',correspondenceId:link.id});
    lexicon.push({id:itemQid+':'+game,qid:itemQid,game,kind:'item',japanese:link.japanese,chinese:link.chinese,candidateIds:[id]});
  }

  const fields=visible.nativeFields.fields.map(field=>{
    if(field.operation!=='original_location_then_literal')return field;
    const locations=new Map(field.locations.map(location=>[location.qid,{...location,citations:[...location.citations]}]));
    const existing=new Set(locations.keys());
    for(const row of sourceRecords) {
      if(!row.qid.startsWith(mapNames)||existing.has(row.qid)||row.mode!=='whole_static_record'||/[\r\n\[\]\\]/.test(row.outputText))continue;
      if(!locations.has(row.qid))locations.set(row.qid,{qid:row.qid,japanese:row.japanese,citations:[]});
      const location=locations.get(row.qid);
      if(location.japanese!==row.japanese)throw Error('Changed location name '+row.qid);
      for(const id of row.candidateIds)location.citations.push({...candidates.get(id),candidateId:id,quote:row.outputText});
    }
    return {...field,locations:[...locations.values(),...versionLocations]};
  });
  const {rows,itemPockets}=compileItemAndBlenderFields(checkedCsv,candidates);
  const desktopRecords=[...compileContestAndPokeblock(sourceRecords,lexicon,candidates),...rows,
    ...compileNativePrintedFields(root,sourceRecords,candidates,lexicon)];
  for(const row of desktopRecords.filter(row=>row.kind==='contest_category'||row.kind==='pokeblock_list'&&/PokeBlock$/.test(row.qid))) {
    const kind=row.kind==='contest_category'?'contest_category':'pokeblock';
    lexicon.push({qid:row.qid,game:row.game,kind,japanese:row.matchText,chinese:row.outputText,candidateIds:row.candidateIds});
  }
  return {lexicon,candidates:[...candidates.values()],sourceRecords,desktopRecords,itemPockets,visible:{...visible,nativeFields:{...visible.nativeFields,fields}}};
}
