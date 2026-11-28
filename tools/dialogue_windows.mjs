import {sha256} from './corpus_common.mjs';
import {sourcePrint} from './source_records.mjs';
import {project} from './japanese_source_matcher.mjs';

const blender='rs.common.strings2.gOtherText_Blender';
const key=text=>project(text,{display:true}).key;
const quoteKey=text=>text.replace(/\s+/gu,'');
const identifyingCharacters=text=>(text.replace(/\uE000[^\uE001]+\uE001/g,'').match(/[\p{L}\p{N}]/gu)||[]).length;
export const dialogueTextPair=(type,japanese,chinese)=>sha256(Buffer.from(JSON.stringify([type,japanese,chinese])));

export function registerCompleteDialogueWindows(compiled,records) {
  const whole=new Map(records.filter(row=>row.mode==='whole_static_record'||row.mode==='named_template').map(row=>[row.id,row]));
  let added=0;
  for(const source of compiled) {
    if(source.windows.length!==1)continue;
    const [window]=source.windows;
    const record=whole.get(source.qid+':'+source.game);
    if(!record||window.parts.length||window.confirmedRetained||window.confirmedPartial||window.waitingForScroll||
      !record.types.includes(source.type)||window.start!==0||
      JSON.stringify(record.matchText.trimEnd().split('\n').map(key))!==JSON.stringify(window.lines.map(key)))continue;
    window.parts.push({from:0,to:window.lines.length,start:0,end:record.chinese.length,quote:record.chinese,
      output:record.outputText.trimEnd(),evidence:'complete_original_dialogue_record'});
    added++;
  }
  return added;
}

export function introNameConfirmation(records,candidates) {
  const qid='rs.script.birch_speech.gBirchSpeech_SoItsPlayer';
  const record=records.find(row=>row.qid===qid);
  const windows=printedWindows(record?.japanese??'');
  if(record?.game!=='both'||windows.length!==1||windows[0].lines.length!==1||
    !windows[0].lines[0].startsWith('\uE000PLAYER\uE001\uE000KUN\uE001'))throw Error('Changed Birch name confirmation');
  return ['ruby','sapphire'].map(game=>{
    const originals=candidates.filter(row=>row.qid===qid&&row.game===game&&String(row.sourceLine)==='4201');
    const [original]=originals,printed=sourcePrint(original?.chinese??'','zh');
    if(originals.length!==1||printed.reason||printed.slots.length!==2||!['PLAYER','KUN'].every(slot=>printed.slots.includes(slot)))
      throw Error('Changed original Birch name confirmation '+game);
    return {qid,game,type:'intro_dialog',candidateIds:[original.id],bindings:{'[玩家]':'PLAYER','[占位符]':'KUN'},
      windows:[{...windows[0],standalone:true,parts:[{from:0,to:1,start:0,end:original.chinese.length,quote:original.chinese,
        output:printed.value,evidence:'original_intro_name_confirmation'}]}]};
  });
}

export function recoverReviewedDialogueVersions(sources,candidates,scriptReview) {
  const byId=new Map(candidates.map(candidate=>[candidate.id,candidate]));
  const registered=new Set(sources.map(source=>source.id));
  const bySource=new Map();
  for(const candidate of candidates) {
    if(candidate.evidence!=='exact_english_bytes_candidate'||!candidate.sourceFile||!candidate.sourceSymbol)continue;
    const id=candidate.qid+':'+candidate.game;
    if(!bySource.has(id))bySource.set(id,[]);
    bySource.get(id).push(candidate);
  }
  const recovered=[];
  for(const source of sources) {
    if(source.kind!=='dialogue'||!source.types.includes('field_dialog'))continue;
    const pair=dialogueTextPair('field_dialog',source.japanese,source.chinese);
    if(!scriptReview.records[pair])continue;
    const game=source.game==='ruby'?'sapphire':'ruby',id=source.qid+':'+game;
    if(registered.has(id))continue;
    const verified=source.candidateIds.map(candidateId=>byId.get(candidateId)).find(candidate=>
      candidate?.evidence==='symbol_or_rev0_alias_and_exact_english_bytes'&&candidate.sourceFile&&candidate.sourceSymbol);
    if(!verified)continue;
    const matches=(bySource.get(id)??[]).filter(candidate=>candidate.sourceFile===verified.sourceFile&&
      candidate.sourceSymbol===verified.sourceSymbol&&candidate.offsetWithinSymbol===verified.offsetWithinSymbol);
    // Identical English occurs in different scenes. Follow the audited script
    // symbol and reuse a review only when the version's RSC bytes also agree.
    if(matches.length!==1||matches[0].chinese!==source.chinese)continue;
    recovered.push({...source,id,game,candidateIds:[matches[0].id],selection:'reviewed_original_dialogue_symbol'});
    registered.add(id);
  }
  return recovered;
}

// Index complete native two-line states. A line being printed after a normal
// line break is not a separate state. Scroll keeps the second row; clear drops it.
export function printedWindows(source,printLine=raw=>sourcePrint(raw,'jp')) {
  const fields=source.split(/\\([nrc])/);
  const windows=[];
  let lines=[],page=0,line=0,position=0,scrolling=false;
  for(let index=0;index<fields.length;index+=2) {
    const printed=printLine(fields[index]);
    if(printed.reason)return [];
    lines.push(printed.value);
    const next=fields[index+1];
    if(next!=='n') {
      if(lines.length<=2&&lines.every(value=>value.trim()))windows.push({position,page,start:line+1-lines.length,lines,
        completePage:!scrolling&&next!=='r'});
      position++;
    }
    if(next==='c'){lines=[];page++;line=0;scrolling=false;}
    else {if(next==='r'){lines=lines.slice(-1);scrolling=true;}line++;}
  }
  return windows;
}

function nativePages(windows) {
  const pages=new Map();
  for(const window of windows) {
    if(!pages.has(window.page))pages.set(window.page,[]);
    const lines=pages.get(window.page);
    for(const [offset,line] of window.lines.entries())lines[window.start+offset]=line;
  }
  return pages;
}

function buildAnchorIndex(records,rules,reviewedSources=[],includeScroll=false) {
  const index=new Map();
  function add(game,japanese,quote,witnesses) {
    const jp=key(japanese),printed=sourcePrint(quote,'zh');
    if(jp.length<6||jp.includes('\uE000')||printed.reason||printed.slots.length||!quoteKey(printed.value))return;
    const id=game+':'+jp;
    if(!index.has(id))index.set(id,new Map());
    const outputs=index.get(id),zh=quoteKey(printed.value);
    if(!outputs.has(zh))outputs.set(zh,new Set());
    for(const witness of witnesses)outputs.get(zh).add(witness);
  }
  for(const row of records)if(row.kind==='dialogue'&&row.mode==='whole_static_record'&&
      !/\\[rc]/.test(row.japanese)&&printedWindows(row.japanese).length===1)
    add(row.game,row.matchText,row.chinese,row.candidateIds);
  for(const rule of rules)if(rule.type==='field_dialog'&&rule.disposition==='original_rsc_span') {
    for(const citation of rule.citations)for(const game of citation.game==='both'?['ruby','sapphire']:[citation.game])
      add(game,rule.searchText,citation.quote,[rule.id]);
  }
  for(const {row,type,windows,parts} of reviewedSources)if(type==='field_dialog') {
    const pages=includeScroll?nativePages(windows):null;
    for(const part of parts) {
      // Legacy reviewed units can survive on overlapping rows. Only export
      // explicitly gated ranges when their lines cannot appear on one frame.
      const window=windows.find(w=>w.page===part.page&&w.start<=part.from&&w.start+w.lines.length>=part.to);
      const lines=window?window.lines.slice(part.from-window.start,part.to-window.start):
        part.requiresObservedRange?pages?.get(part.page)?.slice(part.from,part.to):null;
      if(lines?.length===part.to-part.from&&!lines.includes(undefined))
        add(row.game,lines.join('\n'),part.quote,row.candidateIds);
    }
  }
  return index;
}

function originalParagraphs(chinese) {
  const paragraphs=[];
  let start=0;
  for(const quote of chinese.split('\\p')) {
    const printed=sourcePrint(quote,'zh');
    if(!printed.reason&&quoteKey(printed.value))paragraphs.push({quote,start,end:start+quote.length,
      output:printed.value,key:quoteKey(printed.value)});
    start+=quote.length+2;
  }
  return paragraphs;
}

function anchoredParts(row,windows,paragraphs,index) {
  if(windows.length<2)return [];
  const parts=[];
  for(const window of windows) {
    if(!window.completePage)continue;
    const approved=index.get(row.game+':'+key(window.lines.join('\n')));
    if(approved?.size!==1)continue;
    const matches=paragraphs.filter(p=>approved.has(p.key));
    if(matches.length===1)parts.push({...matches[0],page:window.page,from:window.start,to:window.start+window.lines.length,
      evidence:'independent_original_page',witnesses:[...approved.get(matches[0].key)].sort()});
  }
  return parts.some((part,i)=>i>0&&part.start<parts[i-1].end)?[]:parts;
}

function compatible(a,b) {
  if(a.page<b.page||a.page===b.page&&a.to<=b.from)return a.end<=b.start;
  if(a.page>b.page||a.page===b.page&&a.from>=b.to)return a.start>=b.end;
  return false;
}

function reviewedCopyParts(copies) {
  const byRange=new Map();
  for(const {parts,witnesses} of copies)for(const part of parts) {
    const id=JSON.stringify([part.page,part.from,part.to,part.start,part.end,!!part.fullyVisible,!!part.requiresObservedRange]);
    if(!byRange.has(id))byRange.set(id,{...part,witnesses:new Set()});
    for(const witness of witnesses)byRange.get(id).witnesses.add(witness);
  }
  const proposals=[...byRange.values()];
  return proposals.filter(part=>proposals.every(other=>other===part||compatible(part,other))).map(part=>({...part,
    evidence:'identical_reviewed_dialogue_record',witnesses:[...part.witnesses].sort()}));
}

function slotVisible(row,part,lines) {
  return part.slots.every(slot=>Object.values(row.bindings).includes(slot)&&lines.some(line=>line.includes('\uE000'+slot+'\uE001')));
}

function visiblePart(row,part,window) {
  const windowEnd=window.start+window.lines.length;
  if(part.page!==window.page||part.from>=windowEnd||part.to<=window.start)return [];
  if(part.fullyVisible&&(part.from<window.start||part.to>windowEnd))return [];
  if(part.requiresObservedRange&&part.to>windowEnd)return [];
  const from=Math.max(part.from-window.start,0),to=Math.min(part.to-window.start,window.lines.length);
  if(part.slots?.length&&!slotVisible(row,part,window.lines.slice(from,to)))return [];
  return [{from,to,start:part.start,end:part.end,quote:part.quote,output:part.output,evidence:part.evidence,
    ...(part.requiresObservedRange?{requiresObservedFrom:part.from}:{}),...(part.witnesses?{witnesses:part.witnesses}:{})}];
}

function hasContinuousCompletion(row,part,windows) {
  return windows.some(window=>{
    if(!visiblePart(row,part,window).length)return false;
    let current=window;
    while(current.start>part.from) {
      const previous=windows.find(w=>w.position===current.position-1&&w.page===current.page);
      if(!previous||previous.start+1!==current.start||previous.lines.at(-1)!==current.lines[0])return false;
      current=previous;
    }
    return true;
  });
}

function exactWitnessParts(source,paragraphs,index,approved,includeScroll=false) {
  const {row,windows}=source;
  const ranges=new Map();
  const sources=includeScroll?[...nativePages(windows)].map(([page,lines])=>({page,start:0,lines})):windows;
  for(const {page,start,lines} of sources) {
    for(let from=0;from<lines.length;from++)for(let to=from+1;to<=lines.length;to++) {
      const span=lines.slice(from,to);
      if(span.includes(undefined))continue;
      const jp=key(span.join('\n')),id=[page,start+from,start+to].join(':');
      if(!index.has(row.game+':'+jp))continue;
      if(!ranges.has(jp))ranges.set(jp,new Map());
      ranges.get(jp).set(id,{page,from:start+from,to:start+to});
    }
  }
  const proposals=[];
  for(const [jp,positions] of ranges) {
    const evidence=index.get(row.game+':'+jp);
    if(evidence?.size!==1||positions.size!==1||identifyingCharacters(jp)<6)continue;
    const native=[...positions.values()][0];
    // An independently attested complete Japanese unit may sit within a
    // scrolling page. Match it only at original Chinese print boundaries.
    const matches=[];
    const originals=includeScroll?[{quote:row.chinese,start:0}]:paragraphs;
    for(const paragraph of originals) {
      const pieces=paragraph.quote.split(includeScroll?/\\[nlp]/:/\\[nl]/);
      let start=paragraph.start;
      for(let from=0;from<pieces.length;from++) {
        let end=start+pieces[from].length;
        for(let to=from;to<pieces.length;to++) {
          if(to>from)end+=pieces[to].length+2;
          const quote=row.chinese.slice(start,end),printed=sourcePrint(quote,'zh');
          const chinese=printed.reason?null:quoteKey(printed.value);
          if(chinese&&evidence.has(chinese))matches.push({start,end,quote,output:printed.value,witnesses:[...evidence.get(chinese)].sort()});
        }
        start+=pieces[from].length+2;
      }
    }
    if(matches.length!==1)continue;
    const candidate={...native,...matches[0],evidence:includeScroll?'independent_original_scroll_unit':'independent_original_unit',
      ...(native.to-native.from>2?{requiresObservedRange:true}:{fullyVisible:true})};
    if(candidate.requiresObservedRange&&!hasContinuousCompletion(row,candidate,windows))continue;
    if(approved.every(part=>compatible(part,candidate)))proposals.push(candidate);
  }
  return proposals.filter(part=>proposals.every(other=>other===part||compatible(other,part)));
}

function boundedPages(source,paragraphs,approved) {
  const {row,windows}=source;
  if(!approved.length||row.mode!=='whole_static_record')return [];
  const complete=new Map(windows.filter(w=>w.completePage).map(w=>[w.page,w]));
  const boundaries=[{page:-1,paragraph:-1,witnesses:row.candidateIds}];
  for(const part of approved) {
    const window=complete.get(part.page);
    const paragraph=paragraphs.findIndex(p=>p.start===part.start&&p.end===part.end);
    if(window&&part.from===0&&part.to===window.lines.length&&paragraph>=0)
      boundaries.push({page:part.page,paragraph,witnesses:part.witnesses??row.candidateIds});
  }
  if(boundaries.length===1)return [];
  boundaries.sort((a,b)=>a.page-b.page);
  boundaries.push({page:Math.max(...windows.map(w=>w.page))+1,paragraph:paragraphs.length,witnesses:row.candidateIds});
  const parts=[];
  for(let i=1;i<boundaries.length;i++) {
    const before=boundaries[i-1],after=boundaries[i],window=complete.get(before.page+1);
    if(!window||after.page-before.page!==2||after.paragraph-before.paragraph!==2)continue;
    // One entire Japanese page and one entire original Chinese paragraph
    // remain between independently verified endpoints or the record boundary.
    const paragraph=paragraphs[before.paragraph+1];
    const part={...paragraph,page:window.page,from:0,to:window.lines.length,fullyVisible:true,
      evidence:'bounded_original_page',witnesses:[...new Set([...before.witnesses,...after.witnesses])].sort()};
    if(approved.every(other=>compatible(other,part)))parts.push(part);
  }
  return parts;
}

export function applyDialogueAmbiguityReview(sources,compiled,review) {
  if(review.schemaVersion!==1||!Array.isArray(review.groups))throw Error('Invalid dialogue ambiguity review');
  const byId=new Map(compiled.map(row=>[row.qid+':'+row.game,row]));
  const ids=new Set();
  for(const {id,reason,members} of review.groups) {
    if(!id||ids.has(id)||!reason?.trim()||members.length<2)throw Error('Invalid dialogue ambiguity group '+id);
    ids.add(id);
    let signature;
    for(const [preference,{qid,position,start,quote}] of members.entries()) {
      const versions=sources.filter(source=>source.qid===qid);
      if(new Set(versions.map(source=>source.game)).size!==2)throw Error('Missing original dialogue version '+qid);
      for(const source of versions) {
        const row=byId.get(source.id),window=row?.windows.find(w=>w.position===position);
        const end=start+quote.length;
        const output=sourcePrint(quote,'zh');
        if(!window||window.equivalentPart||!quote||!Number.isSafeInteger(start)||start<0||
          source.chinese.slice(start,end)!==quote||output.reason||!output.value.trim())
          throw Error('Invalid original dialogue wording '+id+':'+source.id);
        const parts=window.parts;
        const fullyAligned=window.lines.every((unused,i)=>parts.some(p=>p.from<=i&&i<p.to));
        const oneOriginal=parts.length>0&&start>=parts[0].start&&end<=parts.at(-1).end&&parts.every((p,i)=>
          i===0||/^(?:\\[nlp])*$/.test(source.chinese.slice(parts[i-1].end,p.start)));
        if(!fullyAligned||!oneOriginal||!slotVisible(source,output,window.lines))throw Error('Unverified equivalent dialogue span '+id+':'+source.id);
        const current=JSON.stringify([row.type,window.lines.map(key)]);
        signature??=current;
        if(signature!==current)throw Error('Different native dialogue window '+id);
        const earlier=parts.map(p=>p.requiresObservedFrom).filter(Number.isInteger);
        window.equivalentPart={from:0,to:window.lines.length,start,end,quote,output:output.value,
          evidence:'reviewed_equivalent_dialogue_wording',ambiguityReview:id,preference,
          ...(earlier.length?{requiresObservedFrom:Math.min(...earlier)}:{})};
      }
    }
  }
  for(const {from,to,evidence} of review.transitions??[]) {
    if(from===to||!evidence?.trim())throw Error('Invalid dialogue transition '+from+' → '+to);
    for(const game of ['ruby','sapphire']) {
      const previous=byId.get(from+':'+game),next=byId.get(to+':'+game);
      const end=previous?.windows.at(-1),start=next?.windows[0];
      if(!end||!start||start.position!==0||previous.type!==next.type)throw Error('Missing dialogue transition '+from+' → '+to+':'+game);
      start.transitionFrom??=[];
      if(start.transitionFrom.some(link=>link.qid===from))throw Error('Repeated dialogue transition '+from+' → '+to);
      start.transitionFrom.push({qid:from,position:end.position});
    }
  }
}

function reviewedVisibleWindows(row,windows,parts,reviews) {
  const selected=new Map();
  for(const {position,lines,quotes,scene,reordered=false} of reviews) {
    const window=windows.find(window=>window.position===position);
    if(!window||selected.has(position)||!Array.isArray(lines)||lines.length!==window.lines.length||
        lines.some((line,i)=>key(line)!==key(window.lines[i]))||!Array.isArray(quotes)||
        (quotes.length!==1&&quotes.length!==lines.length)||
        (scene!==undefined&&(scene!=='PETALBURG_HOUSE_1'||lines.length!==1||
          row.qid!=='rs.script.PetalburgCity_House1.PetalburgCity_House1_Text_17BB4A'))||
        (reordered&&(!window.completePage||quotes.length!==1||scene!==undefined)))
      throw Error('Changed reviewed visible dialogue window '+row.id+':'+position);
    const samePage=parts.filter(part=>part.page===window.page);
    let previousEnd=-1;
    const visibleParts=quotes.map((quote,i)=>{
      const start=row.chinese.indexOf(quote),end=start+quote.length;
      const output=sourcePrint(quote,'zh');
      const aligned=reordered?samePage.length===0&&parts.some(part=>part.page<window.page&&end<=part.start)&&
        parts.every(part=>end<=part.start||start>=part.end):samePage.some(part=>start>=part.start&&end<=part.end);
      if(!quote||start<0||start<previousEnd||row.chinese.indexOf(quote,start+1)>=0||
          output.reason||output.slots.length||!output.value.trim()||quote.includes('\\p')||
          !aligned)
        throw Error('Unverified original quote in visible dialogue window '+row.id+':'+position);
      previousEnd=end;
      return {from:i,to:quotes.length===1?lines.length:i+1,start,end,quote,output:output.value,
        evidence:scene?'reviewed_original_dialogue_scene':reordered?'reviewed_original_reordered_dialogue_fragment':'reviewed_original_visible_dialogue_fragment',
        ...(scene?{scene}:{})};
    });
    selected.set(position,{visibleParts,...(scene?{scene}:{})});
  }
  return selected;
}

export function compileDialogueWindows(records,review,rules,scriptReview={schemaVersion:1,records:{}}) {
  if(review.schemaVersion!==1||review.translationPolicy!=='rsc-original-only-v1')throw Error('Invalid dialogue alignment review');
  if(scriptReview.schemaVersion!==1||!scriptReview.records)throw Error('Invalid dialogue script review');
  const used=new Set(),usedScriptSources=new Set();
  const compiled=[],queue=[],scrollProofs=new Map();
  const sources=[],pendingByType={},windowsByEvidence={};
  let reviewedWindows=0,anchoredWindows=0,windowsTotal=0,knownScrollWaitWindows=0,confirmedWaitingWindows=0,confirmedPartialWindows=0;
  for(const row of records) {
    const type=row.kind==='dialogue'&&row.types.includes('field_dialog')?'field_dialog':
      row.qid.startsWith(blender)?'blender_message':null;
    if(!type)continue;
    const printZh=row.printZh??(text=>sourcePrint(text,'zh'));
    const windows=printedWindows(row.japanese,row.printJp),parts=[],reviewed=review.records[row.qid];
    const pair=dialogueTextPair(type,row.japanese,row.chinese),script=scriptReview.records[pair];
    if(reviewed&&sha256(Buffer.from(row.japanese))!==reviewed.japaneseSha256)throw Error('Changed reviewed Japanese dialogue '+row.id);
    if(reviewed&&windows.some(w=>w.lines.some(line=>(line.match(/\uE000(?:PLAYER|RIVAL)\uE001/g)||[]).length>1)))
      throw Error('Multiple unbounded name slots in reviewed dialogue line '+row.id);
    for(const unit of reviewed?.units||[]) {
      const {page,from,to,quote,fullyVisible,requiresObservedRange}=unit;
      const start=row.chinese.indexOf(quote),end=start+quote.length;
      const output=printZh(quote);
      if(![page,from,to].every(Number.isSafeInteger)||page<0||from<0||to<=from||!quote||start<0||
          row.chinese.indexOf(quote,start+1)>=0||output.reason||!output.value.trim()||
          parts.some(part=>part.end>start||part.page>page||part.page===page&&part.to>from)||
          fullyVisible&&requiresObservedRange||
          !Array.from({length:to-from},(_,i)=>from+i).every(line=>windows.some(w=>w.page===page&&w.start<=line&&line<w.start+w.lines.length)))
        throw Error('Invalid reviewed dialogue span '+row.id+' '+JSON.stringify(unit));
      const part={page,from,to,start,end,quote,fullyVisible,requiresObservedRange,output:output.value,slots:output.slots,evidence:'reviewed_original_dialogue_span'};
      if(fullyVisible&&!windows.some(w=>w.page===page&&w.start<=from&&w.start+w.lines.length>=to&&
        slotVisible(row,part,w.lines.slice(from-w.start,to-w.start))))throw Error('Unseen dialogue slot '+row.id);
      if(requiresObservedRange&&!hasContinuousCompletion(row,part,windows))throw Error('No continuous completion for '+row.id);
      parts.push(part);
      used.add(row.qid);
    }
    for(const [page,from,to,start,end] of script?.spans??[]) {
      const quote=row.chinese.slice(start,end),output=printZh(quote);
      const part={page,from,to,start,end,quote,fullyVisible:to-from<=2,requiresObservedRange:to-from>2,output:output.value,
        slots:output.slots,evidence:'reviewed_original_dialogue_span'};
      const existing=parts.some(p=>p.page===page&&p.from===from&&p.to===to&&p.start===start&&p.end===end);
      if(existing)continue;
      const ambiguousNames=output.slots.length&&nativePages(windows).get(page)?.slice(from,to).some(line=>
        (line.match(/\uE000(?:PLAYER|RIVAL)\uE001/g)||[]).length>1);
      if(![page,from,to,start,end].every(Number.isSafeInteger)||page<0||from<0||to<=from||start<0||end>row.chinese.length||
        end<=start||ambiguousNames||output.reason||!output.value.trim()||parts.some(other=>!compatible(other,part))||
        !hasContinuousCompletion(row,part,windows))throw Error('Invalid grouped dialogue span '+row.id+' '+[page,from,to,start,end].join(':'));
      parts.push(part);
    }
    const retained=script?.retained??[];
    for(const [page,from,to,reason] of retained) {
      const native=nativePages(windows).get(page);
      if(!native||![page,from,to].every(Number.isSafeInteger)||from<0||to<=from||to>native.length||
        native.slice(from,to).includes(undefined)||typeof reason!=='string'||!reason.trim())
        throw Error('Invalid retained script range '+row.id);
    }
    if(script?.source===row.qid)usedScriptSources.add(pair);
    if(row.wholeWindow&&!parts.length)parts.push({page:0,from:0,to:windows[0].lines.length,start:0,end:row.chinese.length,
      quote:row.chinese,output:row.outputText,slots:printZh(row.chinese).slots,fullyVisible:true,evidence:'complete_original_dialogue_record'});
    const visibleWindows=reviewedVisibleWindows(row,windows,parts,script?.source===row.qid?script.visibleWindows??[]:[]);
    sources.push({row,type,windows,parts,pair,retained,visibleWindows});
  }
  const anchors=buildAnchorIndex(records,rules);
  const reviewedAnchors=buildAnchorIndex(records,rules,sources);
  const scrollAnchors=buildAnchorIndex(records,rules,sources,true);
  const signature=source=>JSON.stringify([source.row.game,source.type,source.row.japanese,source.row.chinese]);
  const reviewedCopies=new Map();
  for(const source of sources)if(source.parts.length) {
    const id=signature(source);
    if(!reviewedCopies.has(id))reviewedCopies.set(id,[]);
    reviewedCopies.get(id).push({witnesses:source.row.candidateIds,parts:[...source.parts]});
  }
  for(const [id,copies] of reviewedCopies)reviewedCopies.set(id,reviewedCopyParts(copies));
  for(const source of sources) {
    const {row,type,windows,parts,pair,retained,visibleWindows}=source,paragraphs=originalParagraphs(row.chinese);
    if(windows.length>1) {
      const permitted=part=>!retained.some(([page,from,to])=>part.page===page&&part.from<to&&part.to>from);
      const copies=reviewedCopies.get(signature(source))??[];
      parts.push(...copies.filter(candidate=>permitted(candidate)&&parts.every(part=>compatible(part,candidate))));
      parts.push(...anchoredParts(row,windows,paragraphs,anchors).filter(candidate=>permitted(candidate)&&parts.every(part=>compatible(part,candidate))));
      if(type==='field_dialog') {
        parts.push(...exactWitnessParts(source,paragraphs,reviewedAnchors,parts).filter(permitted));
        parts.push(...boundedPages(source,paragraphs,parts).filter(permitted));
        if(row.japanese.includes('\\r'))parts.push(...exactWitnessParts(source,paragraphs,scrollAnchors,parts,true).filter(permitted));
      }
    }
    parts.sort((a,b)=>a.page-b.page||a.from-b.from);
    const pages=nativePages(windows);
    const mapped=windows.map(window=>{
      const {position,page,start,lines}=window,end=start+lines.length;
      const currentParts=parts.filter(p=>p.page===page&&p.from<end&&p.to>start);
      const waiting=currentParts.filter(p=>(p.requiresObservedRange||p.fullyVisible)&&p.to>end);
      const visible=parts.flatMap(part=>visiblePart(row,part,window));
      const printable=i=>visible.some(p=>p.from<=i&&i<p.to);
      const complete=lines.every((unused,i)=>printable(i));
      const confirmedWaiting=!complete&&waiting.length>0&&lines.every((unused,i)=>
        printable(i)||waiting.some(p=>p.from<=start+i&&start+i<p.to));
      const retainedHere=retained.filter(([p,from,to])=>p===page&&from<end&&to>start);
      const reviewed=i=>printable(i)||currentParts.some(p=>p.from<=start+i&&start+i<p.to);
      const confirmedPartial=!complete&&!confirmedWaiting&&lines.every((unused,i)=>reviewed(i));
      const confirmedRetained=!complete&&!confirmedWaiting&&!confirmedPartial&&lines.every((unused,i)=>
        reviewed(i)||retainedHere.some(([,from,to])=>from<=start+i&&start+i<to));
      const leading=currentParts.filter(part=>part.from<=start&&start<part.to);
      const previousTail=lines.length===2&&leading.length>0&&leading.every(part=>part.from<start&&part.to===start+1);
      const mapped={position,page,start,lines,...(waiting.length?{waitingForScroll:true}:{}),
        ...(row.versionPositions?.has(position)?{versionEvidence:true}:{}),
        ...(confirmedWaiting?{confirmedWaiting:true}:{}),...(confirmedPartial?{confirmedPartial:true}:{}),
        ...(previousTail?{previousTail:true}:{}),
        ...(confirmedRetained?{confirmedRetained:true,retentionReasons:[...new Set(retainedHere.map(([, , ,reason])=>reason))]}:{}),
        parts:visible,...visibleWindows.get(position)};
      if(type==='field_dialog'&&waiting.length)scrollProofs.set(mapped,{
        row,units:waiting.map(part=>({part,native:pages.get(page).slice(part.from,part.to)})),
      });
      return mapped;
    });
    compiled.push({qid:row.qid,game:row.game,type,candidateIds:row.candidateIds,bindings:row.bindings,
      ...(Object.keys(row.termSources??{}).length?{termSources:row.termSources}:{}),windows:mapped});
    if(windows.length<2)continue;
    windowsTotal+=mapped.length;
    for(const window of mapped) {
      const methods=new Set([...window.parts,...(window.visibleParts??[])].map(p=>p.evidence));
      for(const method of methods)windowsByEvidence[method]=(windowsByEvidence[method]??0)+1;
      if(methods.has('reviewed_original_dialogue_span'))reviewedWindows++;
      if(methods.has('independent_original_page'))anchoredWindows++;
    }
    const unresolved=mapped.filter(w=>!w.visibleParts?.length&&!w.lines.every((unused,i)=>w.parts.some(p=>p.from<=i&&i<p.to)));
    knownScrollWaitWindows+=unresolved.filter(w=>w.waitingForScroll).length;
    confirmedWaitingWindows+=unresolved.filter(w=>w.confirmedWaiting).length;
    confirmedPartialWindows+=unresolved.filter(w=>w.confirmedPartial).length;
    if(!unresolved.length)continue;
    const pagination=row.japanese.includes('\\r')?'scroll':'clear';
    const paragraphCount=new Set(mapped.map(w=>w.page)).size===paragraphs.length?'same_count':'different_count';
    const variables=row.mode==='named_template'?'named_slots':'literal';
    const category=[pagination,paragraphCount,variables].join(':');
    pendingByType[category]=(pendingByType[category]??0)+unresolved.length;
    const shape={nativePages:pages.size,originalParagraphs:paragraphs.length,
      longestNativePage:Math.max(...[...pages.values()].map(lines=>lines.length))};
    queue.push({qid:row.qid,game:row.game,type,category,shape,pair,candidateIds:row.candidateIds,japaneseSha256:sha256(Buffer.from(row.japanese)),
      japanese:row.japanese,chinese:row.chinese,paragraphs:paragraphs.map(({start,end,quote})=>({start,end,quote})),windows:unresolved});
  }
  if(Object.keys(review.records).some(qid=>!used.has(qid)))throw Error('Missing dialogue review source');
  if(Object.keys(scriptReview.records).some(pair=>!usedScriptSources.has(pair)))throw Error('Changed grouped dialogue review source');
  const actionable=w=>!w.confirmedWaiting&&!w.confirmedPartial&&!w.confirmedRetained;
  return {compiled,queue,scrollProofs,coverage:{indexedRecords:compiled.length,multipageWindows:windowsTotal,reviewedWindows,anchoredWindows,windowsByEvidence,pendingByType,knownScrollWaitWindows,
    confirmedWaitingWindows,confirmedPartialWindows,confirmedRetainedWindows:queue.reduce((count,row)=>count+row.windows.filter(w=>w.confirmedRetained).length,0),
    recordsWithUnresolvedWindows:queue.length,
    unresolvedWindows:queue.reduce((count,row)=>count+row.windows.length,0),
    windowsNeedingAlignment:queue.reduce((count,row)=>count+row.windows.filter(actionable).length,0)}};
}
