import {sha256} from './corpus_common.mjs';
import {printedWindows} from './dialogue_windows.mjs';
import {project,sourceKind} from './japanese_source_matcher.mjs';
import {sourcePrint} from './source_records.mjs';

const slotPattern=/\uE000([^\uE001]+)\uE001/g;
const slots=text=>[...text.matchAll(slotPattern)].map(([,slot])=>slot);
const key=text=>project(text,{display:true}).key;
const identifying=text=>(text.replace(slotPattern,'').match(/[\p{L}\p{N}]/gu)??[]).length;
const escapeRegex=text=>text.replace(/[.*+?^$${}()|[\]\\]/g,'\\$&');
const cjk='[\\p{Script=Han}，。！？、：；…]';
const softWrap=new RegExp('(?<='+cjk+')\n(?='+cjk+')','gu');

function pattern(text) {
  const pieces=text.split(slotPattern);
  if(pieces.length===1)return {literal:text};
  const regex=pieces.map((part,i)=>{
    if(i%2===0)return escapeRegex(part);
    if(part==='KUN')return '(?:くん|ちゃん)';
    return ['PLAYER','RIVAL'].includes(part)?'.{1,5}':'.*';
  }).join('');
  const tail=pieces.at(-1);
  const suffixes=pieces.at(-2)==='KUN'?['くん'+tail,'ちゃん'+tail]:[tail];
  return {prefix:pieces[0],suffixes,match:new RegExp('^(?:'+regex+')$','u')};
}

function canMatchSameLine(a,b) {
  if(!a.match&&!b.match)return a.literal===b.literal;
  if(!a.match)return b.match.test(a.literal);
  if(!b.match)return a.match.test(b.literal);
  return (a.prefix.startsWith(b.prefix)||b.prefix.startsWith(a.prefix))&&
    a.suffixes.some(left=>b.suffixes.some(right=>left.endsWith(right)||right.endsWith(left)));
}

function possibleLine(raw) {
  // Unsupported variables constrain only the collision check. They never
  // populate a quote or grant permission to translate.
  const value=raw.split(/(\[[^\]]+\])/g).map(piece=>
    sourcePrint(piece,'jp').value??'\uE000UNVERIFIED\uE001').join('');
  return {value};
}

function unregisteredWindows(originalRecords,compiled) {
  const registered=new Set(compiled.filter(r=>r.windows.length).map(r=>r.qid+':'+r.game));
  const result=[];
  for(const source of originalRecords) {
    if(!source.japanese||source.japanese==='[NULL]'||sourceKind(source.qid)!=='dialogue')continue;
    const games=(source.game==='both'?['ruby','sapphire']:[source.game]).filter(game=>!registered.has(source.qid+':'+game));
    if(!games.length)continue;
    const windows=printedWindows(source.japanese,possibleLine);
    const pages=new Map();
    for(const window of windows) {
      if(!pages.has(window.page))pages.set(window.page,[]);
      for(const [i,line] of window.lines.entries())pages.get(window.page)[window.start+i]=key(line);
    }
    for(const window of windows)
      result.push({qid:source.qid,games,start:window.start,nativePage:pages.get(window.page),lines:window.lines.map(line=>pattern(key(line)))});
  }
  return result;
}

function containsSeparateSentence(text) {
  const body=text.trim().replace(/[。！？!?．.…‥」』”’"')）\s]+$/u,'');
  return /[。！？!?]|[.…‥]{2,}/u.test(body);
}

function inspectUnit(window,proof,reviews,reviewedSources) {
  const {part,native}=proof.units[0],from=Math.max(part.from-window.start,0),to=window.lines.length;
  const boundary=sha256(Buffer.from(JSON.stringify([native,part.quote])));
  const review=reviews.units[boundary],wording=reviews.wording.get(boundary);
  if(review?.source===proof.row.qid)reviewedSources.add(boundary);
  if(wording?.source===proof.row.qid)reviewedSources.add(boundary);
  const visibleSlots=new Set(slots(window.lines.slice(from).join('\n')));
  const slotNames=new Set([...slots(native.join('\n')),...(part.slots??[])]);
  const missing=[...slotNames].filter(slot=>!visibleSlots.has(slot));
  const manualPlayer=review?.manualPlayer===true&&missing.length>0&&part.from>=window.start;
  if(manualPlayer&&(!missing.includes('PLAYER')||
      missing.some(slot=>!['PLAYER','KUN'].includes(slot))||
      missing.some(slot=>!part.slots?.includes(slot))))
    throw Error('Changed manual player slots '+proof.row.qid);
  const sessionPlayer=review?.sessionPlayer===true;
  const withoutPlayer=review?.withoutPlayer;
  if(sessionPlayer&&!manualPlayer)throw Error('Missing approved player slots '+proof.row.qid);
  let unnamedPart;
  if(withoutPlayer!==undefined) {
    const printed=sourcePrint(withoutPlayer,'zh');
    if(!manualPlayer||!part.quote.startsWith(withoutPlayer)||
      !/^[，、]?\[玩家\](?:\[占位符\])?[。！？]?$/u.test(part.quote.slice(withoutPlayer.length))||
      printed.reason||printed.slots.length||!printed.value.trim())
      throw Error('Invalid unnamed dialogue quote '+proof.row.qid);
    unnamedPart={from,to,start:part.start,end:part.start+withoutPlayer.length,quote:withoutPlayer,output:printed.value,
      evidence:'reviewed_original_dialogue_early_without_name'};
  }
  if(missing.length&&!manualPlayer)return {reason:'variable_not_visible',slots:missing};
  if(identifying(window.lines.join(''))<4||identifying(window.lines.slice(from).join(''))===0)
    return {reason:'opening_has_too_little_text'};
  if(!review&&(part.quote.includes('\\p')||containsSeparateSentence(part.output)||containsSeparateSentence(native.join('\n'))))
    return {reason:'single_sentence_not_confirmed'};
  const completion=native.map(key);
  const identity=sha256(Buffer.from(JSON.stringify([from,to,completion,wording?.id??part.output.replace(softWrap,''),[...slotNames].sort(),
    ...(manualPlayer?['manualPlayer',sessionPlayer,withoutPlayer]:[])])));
  return {identity,boundary,completion,openingOffset:part.from-window.start,boundaryReview:review?.reason,
    part:{from,to,start:part.start,end:part.end,quote:part.quote,output:part.output,
    evidence:'reviewed_original_dialogue_early_span',earlyDialogueProof:identity,
    ...(manualPlayer?{manualPlayer:true}:{}),
    ...(sessionPlayer?{sessionPlayer:true}:{}),
    ...(unnamedPart?{withoutPlayer:{...unnamedPart,earlyDialogueProof:identity}}:{}),
    ...(wording?{earlyWordingReview:wording.id,preference:wording.preference}:{})}};
}

function reviewedWitnesses(reviews,candidates) {
  const byId=new Map(candidates.map(candidate=>[candidate.id,candidate])),result=new Map();
  for(const {source,unit,quote,candidateIds,reason} of reviews) {
    if(!source||!unit||!quote||!reason?.trim()||result.has(source)||sourcePrint(quote,'zh').reason)throw Error('Invalid early dialogue witness');
    const citations=candidateIds.map(id=>{
      const candidate=byId.get(id);
      const start=candidate?.chinese?.indexOf(quote)??-1;
      if(candidate?.qid!==source||start<0||candidate.chinese.indexOf(quote,start+1)>=0)
        throw Error('Changed early dialogue witness quote '+id);
      return {id,game:candidate.game,start,end:start+quote.length,quote};
    });
    if(!['ruby','sapphire'].every(game=>citations.filter(c=>c.game===game).length===1))
      throw Error('Missing early dialogue witness version '+source);
    result.set(source,{unit,citations});
  }
  return result;
}

function witnessFor(entry,check,witnesses) {
  const witness=witnesses.get(entry.qid),start=entry.start+check.openingOffset;
  if(!witness||witness.unit!==check.boundary||start<0||
    !check.completion.every((line,i)=>line===entry.nativePage[start+i]))return null;
  return witness.citations;
}

export function applyEarlyDialogue(dialogue,originalRecords,boundaries={schemaVersion:1,units:{}},candidates=[]) {
  if(boundaries.schemaVersion!==1||!boundaries.units||
    Object.values(boundaries.units).some(review=>!review.source||!review.reason?.trim()))throw Error('Invalid early dialogue boundary review');
  const {compiled,scrollProofs}=dialogue,groups=new Map(),decisions=[];
  const reviewedSources=new Set(),manualApprovals=new Map(),wording=new Map(),groupIds=new Set();
  for(const {id,reason,members} of boundaries.equivalences??[]) {
    if(!id||groupIds.has(id)||!reason?.trim()||members.length<2)throw Error('Invalid early wording review');
    groupIds.add(id);
    for(const [preference,{source,unit}] of members.entries()) {
      if(!source||!unit||wording.has(unit))throw Error('Invalid early wording review member '+id);
      wording.set(unit,{id,source,preference});
    }
  }
  const reviews={units:boundaries.units,wording};
  const blockers=unregisteredWindows(originalRecords,compiled);
  const witnesses=reviewedWitnesses(boundaries.witnesses??[],candidates),usedWitnesses=new Set();
  for(const row of compiled)if(row.type==='field_dialog')for(const window of row.windows) {
    const lines=window.lines.map(key),signature=JSON.stringify(lines);
    if(!groups.has(signature))groups.set(signature,{lines,members:[]});
    groups.get(signature).members.push({row,window});
  }
  for(const {lines,members} of groups.values()) {
    const membersWithProof=members.filter(({window})=>scrollProofs.has(window));
    if(!membersWithProof.length)continue;
    const versions=new Set(members.map(({row})=>row.game));
    const checks=new Map(membersWithProof.map(({window})=>
      [window,inspectUnit(window,scrollProofs.get(window),reviews,reviewedSources)]));
    const patterns=lines.map(pattern);
    const unknown=blockers.filter(entry=>entry.lines.length===patterns.length&&entry.lines.every((line,i)=>canMatchSameLine(line,patterns[i])));
    const alternateSources=members.map(({row,window})=>({qid:row.qid,game:row.game,position:window.position,
      ...(scrollProofs.has(window)?{continuation:scrollProofs.get(window).units[0].native,quote:scrollProofs.get(window).units[0].part.quote}:{})}));
    for(const {row,window} of membersWithProof) {
      const check=checks.get(window);
      let reason=check.reason;
      const corroborated=[];
      if(!reason)for(const entry of unknown) {
        const citations=witnessFor(entry,check,witnesses);
        if(!citations) {
          reason='unregistered_source_matches';
          break;
        }
        usedWitnesses.add(entry.qid);
        corroborated.push(...citations.filter(c=>c.game===row.game));
      }
      if(!reason&&versions.size!==2)reason='both_versions_not_confirmed';
      if(!reason&&members.some(m=>checks.get(m.window)?.identity!==check.identity))reason='different_or_unverified_continuation';
      if(!reason)window.earlyPart={...check.part,...(corroborated.length?{earlyWitnesses:corroborated}:{})};
      if(!reason&&check.part.manualPlayer&&boundaries.units[check.boundary].source===row.qid) {
        if(!manualApprovals.has(check.boundary))manualApprovals.set(check.boundary,new Set());
        manualApprovals.get(check.boundary).add(row.game);
      }
      const {part,native}=scrollProofs.get(window).units[0];
      decisions.push({qid:row.qid,game:row.game,position:window.position,lines:window.lines,
        reason:reason??'approved',openingVisible:part.from>=window.start,nativeUnit:native,quote:part.quote,sourceIds:row.candidateIds,
        ...(check.boundaryReview?{boundaryReview:check.boundaryReview}:{}),
        ...(check.part?.earlyWordingReview?{wordingReview:check.part.earlyWordingReview}:{}),
        ...(check.part?.manualPlayer?{manualPlayer:true}:{}),
        ...(check.slots?{missingSlots:check.slots}:{}),
        ...(reason==='unregistered_source_matches'?{unregisteredMatches:unknown.map(({qid,games})=>({qid,games}))}:{}),
        ...(!reason&&corroborated.length?{corroborated}:{}),
        ...(reason==='different_or_unverified_continuation'?{alternateSources}:{})});
    }
  }
  if([...Object.keys(boundaries.units),...wording.keys()].some(id=>!reviewedSources.has(id)))
    throw Error('Changed early dialogue boundary review source');
  for(const [id,review] of Object.entries(boundaries.units)) {
    if(review.manualPlayer&&manualApprovals.get(id)?.size!==2)
      throw Error('Manual-player dialogue requires approved windows in both games '+review.source);
  }
  if([...witnesses.keys()].some(qid=>!usedWitnesses.has(qid)))throw Error('Missing early dialogue witness');
  return decisions;
}
