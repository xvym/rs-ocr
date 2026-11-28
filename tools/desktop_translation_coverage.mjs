import {project} from './japanese_source_matcher.mjs';

export function parseHashedDialogueReview(text) {
  // JSON.parse accepts duplicate property names and discards the first decision.
  // The review formats use 64-digit content hashes as object keys.
  const keys=new Set();
  for(const [,key] of text.matchAll(/"([a-f0-9]{64})"\s*:/g)) {
    if(keys.has(key))throw Error('Duplicate dialogue review hash '+key);
    keys.add(key);
  }
  return JSON.parse(text);
}

// Desktop records declare which layouts own their fields. Use that same
// declaration for the lexical allowances outside the full translation scope.
export function desktopWindowKinds(includedTypes, baseKinds, records) {
  const included=new Set(includedTypes);
  const kinds=new Map(Object.entries(baseKinds).map(([type,values])=>[type,new Set(values)]));
  for(const row of records) {
    if(!row.types?.length)throw Error('Missing desktop window for '+row.qid);
    for(const type of row.types) {
      if(!included.has(type)&&(!kinds.has(type)||!row.kind))
        throw Error('Unreachable desktop translation '+row.qid+' in '+type);
      if(row.kind&&kinds.has(type))kinds.get(type).add(row.kind);
    }
  }
  return Object.fromEntries([...kinds].map(([type,values])=>[type,[...values]]));
}

const pair=(qid,game)=>JSON.stringify([qid,game]);
const lines=text=>text.split('\\n').map(line=>project(line,{display:true}).key);
const bufferToken=/\[buffer[0-9]+\]/gi;
const nativeBuffer=/\[STR_VAR_[0-9]+\]/;
const dialogueCorrespondence=new Set(['symbol_or_rev0_alias_and_exact_english_bytes','exact_english_bytes_candidate']);

// Equal page counts are only a way to find review candidates. A candidate
// never becomes a runtime rule unless its original span is reviewed separately.
export function hiddenBufferCandidates(originalRecords, candidates, desktopRecords) {
  const originalQuotes=new Map(),registered=new Set();
  for(const candidate of candidates)if(candidate.qid.startsWith('rs.script.')&&dialogueCorrespondence.has(candidate.evidence)) {
    const key=pair(candidate.qid,candidate.game);
    if(!originalQuotes.has(key))originalQuotes.set(key,new Set());
    originalQuotes.get(key).add(candidate.chinese);
  }
  for(const row of desktopRecords)if(row.mode==='whole_static_record'&&row.matchLines&&row.types.includes('field_dialog'))
    registered.add(JSON.stringify([row.qid,row.game,row.matchLines]));

  const review=[];
  for(const row of originalRecords) {
    if(!row.qid.startsWith('rs.script.')||row.game!=='both')continue;
    const ruby=originalQuotes.get(pair(row.qid,'ruby')),sapphire=originalQuotes.get(pair(row.qid,'sapphire'));
    if(ruby?.size!==1||sapphire?.size!==1)continue;
    const [quote]=ruby;
    if(!sapphire.has(quote))continue;
    const japanese=row.japanese.replace(/\\c$/,'').split('\\c'),chinese=quote.replace(/\\p$/,'').split('\\p');
    if(japanese.length!==chinese.length)continue;
    for(let page=1;page<japanese.length;page++) {
      const native=japanese[page],paragraph=chinese[page];
      if(!native.trim()||/\[|\\r/.test(native)||!japanese.slice(0,page).some(text=>nativeBuffer.test(text)))continue;
      const missing=[...new Set(paragraph.match(bufferToken)??[])].filter(token=>chinese.slice(0,page).some(text=>text.includes(token)));
      if(!missing.length)continue;
      const status=['ruby','sapphire'].every(game=>registered.has(JSON.stringify([row.qid,game,lines(native)])))?
        'reviewed_window_registered':'needs_review';
      review.push({qid:row.qid,page,japanese:native,chinese:paragraph,missing,status});
    }
  }
  return review;
}

export function verifyDesktopCitations(records, candidates) {
  for(const row of records) {
    if(!row.candidateIds?.length)throw Error('Missing desktop citation '+row.qid);
    for(const id of row.candidateIds) {
      const source=candidates.get(id);
      if(!source||source.game!==row.game&&source.game!=='both')
        throw Error('Unavailable desktop citation '+row.qid+' '+id);
      if(!source.quote&&!source.span)continue;
      const [start,end]=source.span??[];
      if(!Number.isSafeInteger(start)||!Number.isSafeInteger(end)||start<0||end<=start||
          !source.quote||source.chinese.slice(start,end)!==source.quote)
        throw Error('Changed desktop citation span '+row.qid+' '+id);
    }
  }
}

export function verifyDialogueQuotes(records,candidates) {
  let checked=0;
  for(const source of records) {
    const originals=source.candidateIds.map(id=>candidates.get(id));
    for(const id of Object.values(source.termSources??{})) {
      const term=candidates.get(id);
      if(!term||term.game!==source.game||!term.qid.startsWith('rs.common.strings.gExpandedPlaceholder_'))
        throw Error('Invalid original dialogue term '+source.qid+' '+id);
    }
    for(const window of source.windows) {
      const parts=[...window.parts,...(window.visibleParts??[]),window.equivalentPart,
        window.earlyPart,window.earlyPart?.withoutPlayer].filter(Boolean);
      for(const {start,end,quote} of parts) {
        if(!quote||!Number.isSafeInteger(start)||!Number.isSafeInteger(end)||start<0||end<=start||
          !originals.length||originals.some(original=>original?.game!==source.game||original.chinese.slice(start,end)!==quote))
          throw Error('Changed original dialogue quote '+source.qid+':'+source.game+':'+window.position);
        checked++;
      }
    }
  }
  return checked;
}

// Match native identities before comparing display rows. Identical OCR text
// from two different scripts or fields is still resolved by the normal matcher.
export function preferSharedRubyWording(originalRecords, lexicon, terms, records, dialogue, candidates) {
  const groupBy = (rows, key) => {
    const groups = new Map();
    for (const row of rows) {
      const id = key(row);
      if (!groups.has(id)) groups.set(id, []);
      groups.get(id).push(row);
    }
    return groups;
  };
  const native = groupBy(originalRecords, row => row.qid);
  const shared = new Set([...native].filter(([,rows]) => {
    const ruby = rows.filter(row => row.game === 'ruby' || row.game === 'both');
    const sapphire = rows.filter(row => row.game === 'sapphire' || row.game === 'both');
    return ruby.length === 1 && sapphire.length === 1 && ruby[0].japanese === sapphire[0].japanese;
  }).map(([qid]) => qid));
  const decisions = [];
  const groups = (rows, key) => groupBy(rows.filter(row => shared.has(row.qid)), key).values();
  const byVersion = (rows, game) => rows.filter(row => row.game === game);
  const tokens = text => (text.match(/\[[^\]]+\]|\\v\\h[0-9a-f]{2}/gi) ?? []).sort().join('\0');
  const variants = (rows, field) => [...new Set(rows.map(row => row[field]))];
  const evidence = rows => [...new Set(rows.flatMap(row => row.candidateIds ??
    row.citations.map(citation => citation.candidateId)))].map(id => candidates.get(id));
  const apply = (rows, key, value, channel) => {
    for (const group of groups(rows, key)) {
      const ruby = byVersion(group, 'ruby'), sapphire = byVersion(group, 'sapphire');
      const rubyTexts = variants(ruby, value), sapphireTexts = variants(sapphire, value);
      const [chosen] = rubyTexts, [alternate] = sapphireTexts;
      if (!chosen || !alternate || chosen === alternate || rubyTexts.length !== 1 ||
          sapphireTexts.length !== 1 || tokens(chosen) !== tokens(alternate)) continue;
      const rubySources = evidence(ruby), sapphireSources = evidence(sapphire);
      if (!rubySources.length || !sapphireSources.length ||
          rubySources.some(source => source?.qid !== ruby[0].qid || source.game !== 'ruby') ||
          sapphireSources.some(source => source?.qid !== sapphire[0].qid || source.game !== 'sapphire')) continue;
      const quotes = originals => new Set(originals.map(source => source.quote ?? source.chinese));
      const rubyQuotes = quotes(rubySources), sapphireQuotes = quotes(sapphireSources);
      if (rubyQuotes.size !== 1 || sapphireQuotes.size !== 1 || rubyQuotes.has([...sapphireQuotes][0])) continue;
      const ids = rubySources.map(source => source.id);
      for (const row of sapphire) {
        row[value] = chosen;
        if (row.candidateIds) row.candidateIds = [...new Set([...row.candidateIds, ...ids])];
        else row.citations = [...new Map([...row.citations,...ruby.flatMap(peer => peer.citations)]
          .map(citation => [citation.candidateId,citation])).values()];
      }
      decisions.push({qid:ruby[0].qid, channel, chosen, alternate});
    }
  };
  apply(lexicon, row => JSON.stringify([row.qid,row.kind,row.japanese,row.role]), 'chinese', 'term');
  apply(terms, row => JSON.stringify([row.qid,row.kind,row.japanese]), 'chinese', 'binding_term');
  apply(records, row => JSON.stringify([row.qid,row.mode,row.kind,row.types,row.japanese,
    row.matchText,row.matchLines,row.context,row.tokens,row.bindings]), 'outputText', 'record');

  for (const sources of groups(dialogue, row => JSON.stringify([row.qid,row.type,row.bindings]))) {
    const ruby = byVersion(sources,'ruby'), sapphire = byVersion(sources,'sapphire');
    if (ruby.length !== 1 || sapphire.length !== 1) continue;
    const [preferred] = ruby, [other] = sapphire;
    const terms = source => JSON.stringify(Object.entries(source.termSources ?? {}).sort()
      .map(([name,id]) => [name,candidates.get(id)?.chinese]));
    if (terms(preferred) !== terms(other)) continue;
    const windowKey = window => JSON.stringify([window.position,window.page,window.start,window.lines]);
    const windows = new Map(preferred.windows.map(window => [windowKey(window), window]));
    for (const window of other.windows) {
      const peer = windows.get(windowKey(window));
      if (!peer) continue;
      for (const field of ['parts','visibleParts']) {
        for (const part of window[field] ?? []) {
          const {start,end,quote,output,...requirements} = part;
          const matches = (peer[field] ?? []).filter(part => {
            const {start,end,quote,output,...otherRequirements} = part;
            return JSON.stringify(otherRequirements) === JSON.stringify(requirements);
          });
          if (matches.length !== 1 || matches[0].quote === quote || matches[0].output === output ||
              tokens(matches[0].quote) !== tokens(quote) || tokens(matches[0].output) !== tokens(output)) continue;
          const picked = matches[0];
          part.preferredWording = {output:picked.output,quote:picked.quote,start:picked.start,end:picked.end,
            candidateIds:preferred.candidateIds};
          decisions.push({qid:other.qid,channel:'dialogue',position:window.position,chosen:picked.quote,alternate:quote});
        }
      }
    }
  }
  return decisions;
}
