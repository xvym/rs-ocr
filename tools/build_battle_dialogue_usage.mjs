import fs from 'node:fs';
import path from 'node:path';
import {fileURLToPath} from 'node:url';
import {sha256} from './corpus_common.mjs';

// Rebuild after prepare_corpus.mjs. The checked-in index keeps desktop builds offline.
const root=path.resolve(path.dirname(fileURLToPath(import.meta.url)),'..');
const read=file=>JSON.parse(fs.readFileSync(path.join(root,file),'utf8'));
const pinned=read('corpus/sources.json').sources.find(s=>s.path==='source archive');
const tree=read('.tools/corpus-source/tree.json');
if(tree.archiveSha256!==pinned.sha256)throw Error('Unexpected game source archive');
const sourceRoot=path.join(root,'.tools/corpus-source','pokeruby-'+pinned.commit);
function source(entry) {
  const bytes=fs.readFileSync(path.join(sourceRoot,entry.path));
  if(sha256(bytes)!==entry.sha256)throw Error('Changed game source '+entry.path);
  return bytes.toString('utf8');
}
const macros=tree.files.find(entry=>entry.path==='include/macros/event.inc');
const definitions=source(macros);
const position=new Map();
for(const [,name,args] of definitions.matchAll(/^\s*\.macro (trainerbattle_\w+) ([^\r\n]+)/gm)) {
  const index=args.split(',').findIndex(arg=>arg.trim().startsWith('lose_text:'));
  if(index>=0)position.set(name,index);
}
const commands=new Map();
const sameAddress=new Map();
for(const file of tree.files.filter(entry=>/^data\/.+\.inc$/.test(entry.path))) {
  const lines=source(file).split(/\r?\n/);
  let labels=[];
  function registerLabels() {
    if(labels.length>1)for(const label of labels)sameAddress.set(label,labels);
    labels=[];
  }
  for(const line of lines) {
    const label=line.match(/^\s*(\w+)::?\s*(?:@.*)?$/)?.[1];
    if(label)labels.push(label);
    else if(!/^\s*(?:@.*)?$/.test(line))registerLabels();
  }
  registerLabels();
  if(!lines.some(line=>/^\s*trainerbattle(?:_\w+)?\s/.test(line)))continue;
  const branches=[];
  for(const [index,line] of lines.entries()) {
    const conditional=line.match(/^\s*\.(if\w*|else|endif)\b\s*([^@]*?)(?:@.*)?$/);
    if(conditional) {
      const [,directive,argument]=conditional;
      if(directive==='endif')branches.pop();
      else if(directive==='else'||directive==='elseif') {
        const branch=branches.at(-1);
        if(!branch||directive==='elseif')throw Error('Unsupported trainer battle conditional '+file.path+':'+(index+1));
        if(branch.game)branch.game=branch.game==='ruby'?'sapphire':'ruby';
      } else {
        const game=argument.trim()==='SAPPHIRE'?(directive==='ifdef'?'sapphire':directive==='ifndef'?'ruby':null):null;
        branches.push({game});
      }
      continue;
    }
    const match=line.match(/^\s*(trainerbattle(?:_\w+)?)\s+([^@]+)/);
    if(!match)continue;
    const [,macro,raw]=match,args=raw.split(',').map(arg=>arg.trim());
    const i=position.get(macro)??(macro==='trainerbattle'&&args[0]==='TRAINER_BATTLE_CONTINUE_SCRIPT'?4:undefined);
    if(i===undefined)throw Error('Unclassified trainer battle at '+file.path+':'+(index+1)+' '+line);
    const symbol=args[i];
    if(!/^\w+$/.test(symbol??''))throw Error('Invalid defeat argument '+line);
    if(!commands.has(symbol))commands.set(symbol,[]);
    const games=['ruby','sapphire'].filter(game=>branches.every(branch=>branch.game===null||branch.game===game));
    if(games.length)commands.get(symbol).push({file:file.path,line:index+1,macro,games,argument:symbol});
  }
}
const {sourceLinks}=read('outputs/s6-corpus/provenance.json');
const verified=new Set(sourceLinks.filter(link=>link.evidence==='symbol_or_rev0_alias_and_exact_english_bytes')
  .map(link=>JSON.stringify([link.qid,link.sourceSymbol,link.sourceFile])));
const rows={};
for(const {sourceSymbol,sourceFile,offsetWithinSymbol,qid,game,evidence} of sourceLinks) {
  if(String(offsetWithinSymbol)!=='0'||!sourceFile||
    !['symbol_or_rev0_alias_and_exact_english_bytes','exact_english_bytes_candidate'].includes(evidence)||
    !verified.has(JSON.stringify([qid,sourceSymbol,sourceFile])))continue;
  const calls=(sameAddress.get(sourceSymbol)??[sourceSymbol]).flatMap(symbol=>commands.get(symbol)??[])
    .filter(call=>call.games.includes(game));
  if(!calls.length)continue;
  rows[qid]??={};
  rows[qid][game]={symbol:sourceSymbol,sourceFile,calls:calls.map(({games,...call})=>call)};
}
const unmatched=[...commands.keys()].filter(symbol=>!Object.values(rows).some(row=>
  Object.values(row).some(use=>use.calls.some(call=>call.argument===symbol)))).sort();
const out={schemaVersion:1,commit:pinned.commit,macroSha256:macros.sha256,rows,unmatched};
const compact=Object.entries(rows).map(([qid,uses])=>'    '+JSON.stringify(qid)+': '+JSON.stringify(uses));
fs.writeFileSync(path.join(root,'corpus/visible-windows/battle-dialogue-usage.json'),
  JSON.stringify(out,null,2).replace(/  "rows": \{[\s\S]*?\n  \},/,'  "rows": {\n'+compact.join(',\n')+'\n  },')+'\n');
console.log(JSON.stringify({nativeDefeatSymbols:commands.size,matchedSources:Object.keys(rows).length,unmatched:unmatched.length}));
