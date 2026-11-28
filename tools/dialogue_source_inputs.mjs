import {sourceKind} from './japanese_source_matcher.mjs';
import {sourcePrint} from './source_records.mjs';
import {printedWindows} from './dialogue_windows.mjs';
import {sha256} from './corpus_common.mjs';

const terms={
  EVIL_TEAM:['Team1','Magma','Aqua'], GOOD_TEAM:['Team2','Aqua','Magma'],
  EVIL_LEADER:['TeamLeader1','Maxie','Archie'], GOOD_LEADER:['TeamLeader2','Archie','Maxie'],
};
const prefix='rs.common.strings.gExpandedPlaceholder_';
const unknown='\uE002';
const token=/\[([^\]]+)\]/g;

export function prepareDialogueSources(original,registered,correspondences,battleUsage) {
  const byQid=new Map();
  for(const candidate of original.candidates) {
    const rows=byQid.get(candidate.qid)??[];
    rows.push(candidate);byQid.set(candidate.qid,rows);
  }
  const records=new Map(original.records.map(row=>[row.qid,row]));
  const known=new Set(registered.map(row=>row.id));
  const extras=[],audit=[],versionLocations=[],recoveredCandidates=[];
  const sourceEntries=new Map(correspondences.sourceEntries.map(entry=>[entry.id,entry]));
  for(const record of original.records) {
    const mapName=record.qid==='rs.common.region_map_entries.sMapName_EVILTEAMHIDEOUT';
    if(!mapName&&sourceKind(record.qid)!=='dialogue')continue;
    for(const game of record.game==='both'?['ruby','sapphire']:[record.game]) {
      const id=record.qid+':'+game;
      if(known.has(id))continue;
      let candidates=(byQid.get(record.qid)??[]).filter(c=>c.game===game);
      if(!candidates.length&&battleUsage.rows[record.qid]?.[game]) {
        const links=correspondences.links.filter(link=>link.qid===record.qid&&link.game===game&&
          link.relation==='reviewed_correspondence'&&link.matchExtent==='record_correspondence'&&
          link.japanese===record.japanese&&link.english===record.english);
        // This loss has a second correspondence containing only the final line.
        const selected=record.qid==='rs.script.trainers.Route120_Text_1BF36B'?
          links.filter(link=>link.sourceEntryId.endsWith(':3799')):links;
        if(selected.length===1) {
          const link=selected[0],entry=sourceEntries.get(link.sourceEntryId);
          if(!entry||entry.game!==game||entry.originalChinese!==link.chinese||
            sha256(Buffer.from(link.chinese))!==entry.originalChineseSha256)
            throw Error('Changed battle dialogue correspondence '+id);
          const candidate={...entry,id:'desktop-correspondence:'+link.id,qid:record.qid,game,
            chinese:link.chinese,correspondenceId:link.id};
          candidates=[candidate];recoveredCandidates.push(candidate);
        }
      }
      const quotes=[...new Set(candidates.map(c=>c.chinese))];
      const jpTerms={},zhTerms={},termSources={};
      for(const [slot,[zhToken,ruby,sapphire]] of Object.entries(terms)) {
        if(!record.japanese.includes('['+slot+']'))continue;
        const qid=prefix+(game==='ruby'?ruby:sapphire),jp=records.get(qid)?.japanese;
        const originals=(byQid.get(qid)??[]).filter(c=>c.game===game);
        if(!jp||originals.length!==1||!originals[0].chinese||/[\[\]\\]/.test(originals[0].chinese))
          throw Error('Changed version placeholder '+qid+':'+game);
        jpTerms[slot]=jp;zhTerms[zhToken]=originals[0].chinese;
        termSources[zhToken]=originals[0].id;
      }
      const expand=(text,values)=>text.replace(token,(all,name)=>values[name]??all);
      const printJp=text=>sourcePrint(expand(text,jpTerms),'jp');
      // Keep the unverified token opaque. It cannot be an OCR match or a variable capture.
      const analyzeJp=text=>printJp(text.replace(token,(all,name)=>
        jpTerms[name]||!sourcePrint(all,'jp').reason?all:unknown));
      const printZh=text=>sourcePrint(expand(text,zhTerms),'zh');
      if(mapName) {
        const jp=printJp(record.japanese),zh=quotes.length===1?printZh(quotes[0]):{reason:'no_unique_original'};
        if(jp.reason||zh.reason||!termSources.Team1||zh.slots.length||/[\r\n]/.test(jp.value+zh.value))
          throw Error('Changed version-specific hideout name '+id);
        versionLocations.push({qid:record.qid,game,versionEvidence:true,japanese:jp.value,
          citations:candidates.map(c=>({...c,quote:zh.value,originalQuote:c.chinese})),
          termCitations:[(byQid.get(prefix+(game==='ruby'?'Magma':'Aqua'))??[]).find(c=>c.id===termSources.Team1)]});
        continue;
      }
      const windows=printedWindows(record.japanese,analyzeJp);
      const tracked=printedWindows(record.japanese,text=>analyzeJp(text.replace(token,(all,name)=>
        jpTerms[name]?'\uE003':all)));
      const versionPositions=new Set(tracked.filter(w=>w.lines.some(line=>line.includes('\uE003'))).map(w=>w.position));
      const team=Object.keys(jpTerms).length>0;
      audit.push({qid:record.qid,game,reason:!quotes.length?'original_correspondence_required':quotes.length>1?
        'conflicting_original_candidates':printJp(record.japanese).reason??printZh(quotes[0]).reason??'whole_source_unregistered',
      nativeWindows:windows.length,independentlyReadableWindows:windows.filter(w=>w.lines.every(line=>!line.includes(unknown))).length,
      versionVariables:team});
      if(quotes.length!==1)continue;
      const jp=printJp(record.japanese),zh=printZh(quotes[0]);
      const bindings={'[玩家]':'PLAYER','[对手]':'RIVAL','[占位符]':'KUN'};
      const whole=windows.length===1&&!jp.reason&&!zh.reason&&jp.slots.every(slot=>zh.slots.includes(slot))&&
        zh.slots.every(slot=>jp.slots.includes(slot)&&Object.values(bindings).includes(slot));
      extras.push({...record,id,game,kind:'dialogue',types:['field_dialog'],chinese:quotes[0],bindings,
        candidateIds:candidates.map(c=>c.id),windowOnly:true,printJp:analyzeJp,printZh,versionPositions,termSources,
        ...(whole?{wholeWindow:true,matchText:jp.value,outputText:zh.value}:{}),
      });
    }
  }
  return {extras,audit,versionLocations,recoveredCandidates};
}
