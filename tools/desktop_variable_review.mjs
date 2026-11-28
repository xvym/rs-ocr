// Native battle_message.c defines these name, ability, move and item
// expansions. Scratch buffers are assigned per message from their callers.
const nativeBattleSlots={
  B_ATK_NAME_WITH_PREFIX:['ACTOR','[LegendPokemon1]'],
  B_DEF_NAME_WITH_PREFIX:['DEFENDER_ACTOR','[LegendPokemon2]'],
  B_EFF_NAME_WITH_PREFIX:['AFFECTED_ACTOR','\\v\\h0E'],
  B_ACTIVE_NAME_WITH_PREFIX:['ACTIVE_ACTOR','\\v\\h0F'],
  B_SCR_ACTIVE_NAME_WITH_PREFIX:['ACTIVE_ACTOR','\\v\\h10'],
  B_CURRENT_MOVE:['MOVE','\\v\\h11'],
  B_LAST_ITEM:['ITEM','\\v\\h13'],
  B_LAST_ABILITY:['ABILITY','\\v\\h14'],
  B_ATK_ABILITY:['ATTACKER_ABILITY','\\v\\h15'],
  B_DEF_ABILITY:['DEFENDER_ABILITY','\\v\\h16'],
  B_EFF_ABILITY:['AFFECTED_ABILITY','\\v\\h18'],
  B_TRAINER1_CLASS:['TRAINER_CLASS','\\v\\h19'],
  B_TRAINER1_NAME:['TRAINER_NAME','\\v\\h1A'],
  B_LINK_PARTNER_NAME:['LINK_NAME','\\v\\h1C'],
  B_LINK_OPPONENT1_NAME:['LINK_NAME','\\v\\h1D'],
  B_LINK_OPPONENT2_NAME:['SECOND_LINK_NAME','\\v\\h1E'],
  B_LINK_SCR_TRAINER_NAME:['LINK_NAME','\\v\\h1F'],
  B_PLAYER_NAME:['PLAYER','\\v\\h20'],
  B_ATK_PREFIX1:['SIDE','\\v\\h24'],
  B_TRAINER1_WIN_TEXT:['SIDE','\\v\\h25'], // This message uses native slot 0x25, the defender-side prefix.
  B_26:['SIDE','\\v\\h26'], // B_TXT_ATK_PREFIX2.
  B_ATK_PREFIX3:['SIDE','\\v\\h28'],
  B_COPY_VAR_1:['POKEMON','[buffer1]'],
  B_COPY_VAR_2:['POKEMON','[buffer2]'],
  B_COPY_VAR_3:['SECOND_POKEMON','[BUFFER3]'],
  B_OPPONENT_MON2_NAME:['SECOND_POKEMON','[占位符]'],
};
const printControls={
  pause32:['PAUSE 32','延时20'],pause127:['PAUSE 127','延时7F'],
  button:['PAUSE_UNTIL_PRESS','等待按键'],flee:['PLAY_SE SE_FLEE','提示音11'],
};
function battle(name,line,first,second,control,options={}) {
  const fields={...nativeBattleSlots,...(first?{B_BUFF1:[first,'\\v\\h00']}:{}),
    ...(second?{B_BUFF2:[second,'[玩家]']}:{}),...options.slots};
  const [jpControl,zhControl]=printControls[control]??[];
  return {qid:'rs.common.battle_strings.BattleText_'+name,line,
    japaneseSlots:Object.fromEntries(Object.entries(fields).map(([token,[role]])=>[token,role])),
    bindings:Object.fromEntries(Object.values(fields).map(([role,token])=>[token,role])),
    types:options.types??['battle_message','battle_prompt'],
    japaneseControls:jpControl?[jpControl]:[],chineseControls:zhControl?[zhControl]:[],
    minimumFixed:options.minimumFixed,windows:options.windows,unrenderedSlots:options.unrenderedSlots,
    boundedSignature:options.boundedSignature,distinctSpeciesPair:options.distinctSpeciesPair,
    slotChoices:options.slotChoices};
}

const fixedBattle=[
  ['AvoidedDamage',6940],['GroundMoveNegate',6941],['OutOfUsablePoke',6947],
  ['WhitedOut',6948,undefined,undefined,'button'],['FellAsleep',6953],['Poisoned',6958],
  ['BadlyPoisoned',6962],['Burned',6964],['Defrosted',6973],['Paralyzed',6974],['InLoveWith',6989],
  ['RaisedSpDef',6996],['RaisedSpDefLittle',6997],['RaisedDefense',6998],['RaisedDefenseLittle',6999],
  ['CoveredVeil',7000],['SafeguardFaded',7002],['MistShroud',7021],['SpikesScattered',7072],
  ['MistProtect',7022],['UproarAwake',7034],['StayedAwake',7044],['StoleSomething',7066],['SpikesHurt',7073],
  ['NaturePower',7091],['CopiedObject',7101],['KnockedOffItem',7108],['ShroudedItself',7113],
  ['MagicCoatBounce',7114],['SnatchedMove',7116],['FoundOne',7119],['HustleUse',7123],
  ['NoMovesLeft',7128],['MoveIsDisabled',7129],['TormentNoUse',7130],['TauntNoUse',7131],['SealedNoUse',7132],
  ['ChoseDestiny',7087],
  ['ProtectedBy',7135],['PreventedBy',7136],['HPRestoredUsing',7137],['MadeUseless',7138],
  ['PreventedPara',7140],['PreventedRomance',7141],['PreventedPoison',7142],['PreventedConfusion',7143],
  ['RaisedFirePower',7144],['AnchorsItself',7145],['HurtOther',7148],['PreventedBurn',7150],
  ['BlocksOther',7151],['RestoredHPByItem',7153],['InfatuatedPoke',7157],['MadeIneffective',7158],
  ['Transformed2',7161],['TookAttack2',7162],['PreventedFlinching',7166],['PreventedOther2',7167],
  ['FledUsingItem',7189,undefined,undefined,'flee'],['FledUsingOther',7190,undefined,undefined,'flee'],
  ['PlayerDefeatedTrainer',7192],['PlayerDefeatedTrainers',7193],['PlayerLostTrainer',7194],
  ['PlayerLostTrainers',7195],['PlayerTiedTrainer',7196],['PlayerTiedTrainers',7197],
  ['FledSingle',7198,undefined,undefined,'flee'],['FledDouble',7199,undefined,undefined,'flee'],
  ['CreptCloser',7242],['CantGetCloser',7243],['WatchingCarefully',7244],['ThrewBlock',7248],
  ['WildAppeared2',7251],['WildAppeared3',7252,undefined,undefined,'pause127'],
  ['WildDoubleAppeared',7253,undefined,undefined,undefined,{distinctSpeciesPair:true}],
  ['SingleWantToBattle2',7255],['DoubleWantToBattle',7256],
  ['SentOutDouble1',7258,undefined,undefined,undefined,{distinctSpeciesPair:true}],['SentOutSingle3',7260],
  ['SentOutDouble2',7261,undefined,undefined,undefined,{distinctSpeciesPair:true}],
  ['SentOutDouble3',7262,undefined,undefined,undefined,{
    slots:{B_LINK_OPPONENT_MON1_NAME:['POKEMON','[Version]'],B_LINK_OPPONENT_MON2_NAME:['SECOND_POKEMON','[Team2]']},
    windows:[{page:0,lastParagraph:1}],
  }],
  ['SentOutDouble4',7266,undefined,undefined,undefined,{minimumFixed:5,distinctSpeciesPair:true}],
  ['SentOutSingle11',7271,undefined,undefined,undefined,{
    slots:{B_LINK_PLAYER_MON2_NAME:['SECOND_POKEMON','[Team1]'],B_LINK_PLAYER_MON1_NAME:['POKEMON','[对手]']},
    windows:[{page:0,lastParagraph:1}],
  }],
  ['TutorialUsed',7302],['Used2',7303],['AddedToDex',7318],
  // The individual berry-effect branches use these six items. The
  // general status-healing branch can print the same Japanese wording.
  ...[['CuredParalysis',7324,'クラボのみ'],['CuredPoison',7325,'モモンのみ'],
    ['CuredBurn',7326,'チーゴのみ'],['CuredFreeze',7327,'ナナシのみ'],
    ['CuredSleep',7328,'カゴのみ'],['CuredConfusion',7329,'キーのみ']].map(([name,line,item])=>
      [name,line,undefined,undefined,undefined,{slotChoices:{ITEM:[item]}}]),
  ['NormalizedStatus',7331],
  ['ChoiceBand',7336],['FocusSash',7337],
  ['PlayerMenu',7343,undefined,undefined,undefined,{types:['battle_message','battle_prompt']}],
];

// The battle script call sites fill these scratch buffers with the named roles
// (e.g. PREPARE_MOVE_BUFFER, PREPARE_TYPE_BUFFER and PREPARE_ITEM_BUFFER).
const scratchBattle=[
  ['TryingToLearnMove',6931,'POKEMON','MOVE'],['CantLearnMore',6932,'POKEMON'],
  ['DeleteMove',6933,undefined,'MOVE'],['DeletedMove',6934,'POKEMON','MOVE'],
  ['StopLearning',6935,undefined,'MOVE','pause32'],['DidNotLearn',6936,'POKEMON','MOVE'],
  ['AttackingStatNoHigher',6980,'BATTLE_STAT'],['DefendingStatNoHigher',6981,'BATTLE_STAT'],
  ['TypeTransform',6992,'TYPE'],
  ['HurtBy',7018,'MOVE'],['FreedFrom',7019,'MOVE'],['Stockpiled',7040,'QUANTITY'],
  ['PickedUpYen',7048,'AMOUNT'],['Transformed',7050,'POKEMON'],['MoveWasDisabled',7057,'MOVE'],
  ['SketchedMove',7062,'MOVE'],['ReducedBy',7065,'MOVE','QUANTITY'],['PerishSongFell',7075,'COUNT'],
  ['MagnitudeCount',7078,'QUANTITY'],['GotFreeFrom',7081,'MOVE'],['TookAttack',7086,'MOVE'],
  // The turn-end scripts use WoreOff for Reflect, Light Screen and Mist.
  // The two StoppedWorking strings have no callers outside the string table.
  ['WoreOff',7028,'MOVE',undefined,undefined,{slotChoices:{
    SIDE:['みかたの','あいての'],MOVE:['リフレクター','ひかりのかべ','しろいきり'],
  }}],
  ['PokeAttack',7088,'ACTOR'],
  ['PreventedOther',7164,'ABILITY'],
  ['Obtained1',7098,'ITEM'],['Obtained2',7099,undefined,'ITEM'],
  ['Obtained3',7100,'ITEM','OLD_ITEM'],['WishTrue',7103,'POKEMON'],
  ['GrudgeLosePP',7112,'MOVE'],['MadeType',7139,'TYPE'],['Traced',7149,'DEFENDER_ACTOR','ABILITY'],
  ['PreventedSwitch',7163,'POKEMON','SECOND_POKEMON',undefined,{unrenderedSlots:['SECOND_POKEMON']}],
  ['UnknownString2',7122,'BERRY_FLAVOR',undefined,undefined,{boundedSignature:true}],
  ...[['UnknownString3',7175],['UnknownString4',7176],['UnknownString6',7178]].map(([name,line])=>
    [name,line,'BATTLE_STAT','STAT_CHANGE',undefined,{boundedSignature:true}]),
  ['FledWild',7191,'POKEMON',undefined,'flee'],['SentOutSingle2',7259,'POKEMON'],
  ['CuriousAbout',7245,'POKEBLOCK'],['EnthralledBy',7246,'POKEBLOCK'],['IgnoredThing',7247,'POKEBLOCK'],
  ['SentOutSingle4',7263,'POKEMON'],['SentOutSingle5',7264,'POKEMON'],
  ['SentOutSingle7',7267,'POKEMON',undefined,undefined,{minimumFixed:5}],
  ['SentOutSingle8',7268,'POKEMON'],['SentOutSingle9',7269,'POKEMON'],['SentOutSingle10',7270,'POKEMON'],
  ['WithdrewPoke1',7276,'POKEMON'],['WithdrewPoke2',7277,'POKEMON'],['WithdrewPoke3',7278,'POKEMON'],
  ['CuredStatus',7330,'STATUS',undefined,undefined,{slotChoices:{ITEM:['ラムのみ','メンタルハーブ']}}],
];
export const reviewedBattleTemplates=[...fixedBattle,...scratchBattle].map(entry=>battle(...entry));

// One definition per original source record. Each page selection names the
// exact Chinese paragraph (or line span) sharing the observed native event.
function stringTemplate(qid,line,roles,{player=false,honorific=false,unrenderedSlots,windows,types=['field_dialog'],controls=[],minimumFixed=6}={}) {
  const japaneseSlots={},bindings={};
  for(const [index,role] of roles.entries()) {
    if(!role)continue;
    const number=index+1;
    japaneseSlots['STR_VAR_'+number]=role;
    bindings['[buffer'+number+']']=role;
    if(number===3)bindings['[BUFFER3]']=role;
  }
  if(player) {
    japaneseSlots.PLAYER='PLAYER';
    bindings['[玩家]']='PLAYER';
  }
  if(honorific) {
    japaneseSlots.KUN='KUN';
    bindings['[占位符]']='KUN';
  }
  return {qid,line,types,japaneseSlots,bindings,minimumFixed,unrenderedSlots,
    japaneseControls:controls.map(([jp])=>jp),chineseControls:controls.map(([,zh])=>zh),
    windows:windows?.map(page=>typeof page==='number'?{page}:page)};
}

const stories=Array.from({length:36},(_,i)=>[
  'storyteller.gTextStoryteller_Story'+(i+1)+'Text',2880+3*i,['COUNT',null,'LINK_NAME'],
  {windows:[0,1,2]},
]);
stories.push(['storyteller.gTextStoryteller_BirthOfANewLegend',2872,['COUNT','STORY_ACTION'],{windows:[1]}]);
const field=[
  ['SlateportCity.SlateportCity_Text_164682',11,['POKEMON'],{minimumFixed:4}],
  ['SlateportCity.SlateportCity_Text_1646FC',14,['POKEMON'],{player:true}],
  ['SlateportCity.SlateportCity_Text_164775',16,['POKEMON']],
  ['LilycoveCity.LilycoveCity_Text_167B55',144,[],{player:true,honorific:true,unrenderedSlots:['PLAYER','KUN']}],
  ['LittlerootTown.LittlerootTown_Text_16ADF2',251,['LINK_NAME'],{unrenderedSlots:['LINK_NAME']}],
  ['Route109.Route109_Text_16E433',387,['LINK_NAME'],{minimumFixed:5,unrenderedSlots:['LINK_NAME']}],
  ['Route109.Route109_Text_16E446',388,['LINK_NAME'],{unrenderedSlots:['LINK_NAME'],windows:[0,1,2]}],
  ['Route110.UnknownString_816F657',433,['LINK_NAME'],{unrenderedSlots:['LINK_NAME']}],
  ['LittlerootTown_MaysHouse_1F.LittlerootTown_BrendansHouse_1F_Text_1731C6',598,['NEIGHBOR_CHILD']],
  ['LittlerootTown_MaysHouse_2F.LittlerootTown_BrendansHouse_2F_Text_1737AE',606,[],
    {player:true,honorific:true,minimumFixed:4,unrenderedSlots:['KUN'],windows:[0,1,3]}],
  ['LittlerootTown_ProfessorBirchsLab.LittlerootTown_ProfessorBirchsLab_Text_17453C',629,[],
    {player:true,unrenderedSlots:['PLAYER'],windows:[{page:0,paragraph:0,lines:[0,2]}]}],
  ['PacifidlogTown_House2.PacifidlogTown_House2_Text_1792F2',815,['COUNT'],{windows:[0]}],
  ['PacifidlogTown_House3.PacifidlogTown_House3_Text_17940E',820,['POKEMON','SECOND_POKEMON'],{windows:[0,1,2]}],
  ['PacifidlogTown_House3.PacifidlogTown_House3_Text_1794C4',821,['POKEMON']],
  ['PacifidlogTown_House3.PacifidlogTown_House3_Text_1794DF',822,['POKEMON']],
  ['SlateportCity_House1.SlateportCity_House1_Text_17D505',958,['POKEMON'],{windows:[0]}],
  ['SlateportCity_House1.SlateportCity_House1_Text_17D5B0',960,['POKEMON'],{windows:[0,1]}],
  ['SlateportCity_House1.SlateportCity_House1_Text_17D63A',962,['POKEMON'],{windows:[0]}],
  ['SlateportCity_House1.SlateportCity_House1_Text_17D6CC',963,['POKEMON'],{windows:[{page:0,scrollStarts:[0]},{page:1,paragraph:2}]}],
  ['SlateportCity_PokemonFanClub.SlateportCity_PokemonFanClub_Text_17DB89',970,['POKEMON'],
    {windows:[{page:0,scrollStarts:[0],lines:[0,2]},1]}],
  ['MauvilleCity_GameCorner.UnknownString_8181E93',1133,['ITEM']],
  ['RustboroCity_DevonCorp_2F.RustboroCity_DevonCorp_2F_Text_183023',1181,['ITEM'],{player:true,windows:[0,1]}],
  ['RustboroCity_DevonCorp_2F.RustboroCity_DevonCorp_2F_Text_183124',1183,[null,'POKEMON'],
    {windows:[{page:1,paragraph:2}]}],
  ['RustboroCity_DevonCorp_2F.RustboroCity_DevonCorp_2F_Text_18319E',1184,[null,'POKEMON'],{player:true}],
  ['RustboroCity_House1.RustboroCity_House1_Text_184EBA',1240,['POKEMON','SECOND_POKEMON'],{windows:[0,1,2]}],
  ['RustboroCity_House1.RustboroCity_House1_Text_184F8F',1242,['POKEMON']],
  ['FortreeCity_House1.FortreeCity_House1_Text_18568C',1261,['POKEMON','SECOND_POKEMON'],
    {windows:[0,{page:1,paragraph:2,scrollStarts:[1]}]}],
  ['FortreeCity_House1.FortreeCity_House1_Text_1856F7',1262,['POKEMON','SECOND_POKEMON'],{windows:[0,1]}],
  ['FortreeCity_House1.FortreeCity_House1_Text_185737',1263,['POKEMON'],
    {windows:[{page:0,scrollStarts:[0],lines:[0,2]}]}],
  ['LilycoveCity_ContestLobby.LilycoveCity_ContestLobby_Text_188845',1390,[null,'COUNT'],{windows:[0,1]}],
  ['LilycoveCity_ContestLobby.UnknownString_8188890',1391,[null,'COUNT'],{windows:[{page:0,scrollStarts:[0]}]}],
  ['LilycoveCity_ContestLobby.LilycoveCity_ContestLobby_Text_188C19',1400,['POKEMON'],{player:true}],
  ...[['18A400',1457,[{page:0,scrollStarts:[1]},1]],['18A48D',1458,[0,1]],['18AB0A',1472,[0,1]],
    ['18AB41',1473,[0,1]],['18ACC7',1477,[0]],['18AD05',1478,[0,1,2]],['18AE63',1481,[0,1,2]],
    ['18AEF5',1482,[0,1,{page:2,scrollStarts:[0]}]],['18B030',1485,[{page:0,scrollStarts:[0]}, {page:1,paragraph:2}]],
    ['18B0C8',1486,[0,2,3]]].map(([id,line,windows])=>
      ['LilycoveCity_PokemonTrainerFanClub.LilycoveCity_PokemonTrainerFanClub_Text_'+id,line,['LINK_NAME'],{windows}]),
  ['LilycoveCity_MoveDeletersHouse.LilycoveCity_MoveDeletersHouse_Text_18B6D0',1505,['POKEMON']],
  ['LilycoveCity_MoveDeletersHouse.LilycoveCity_MoveDeletersHouse_Text_18B6F2',1506,['POKEMON','MOVE'],{minimumFixed:5}],
  ['LilycoveCity_MoveDeletersHouse.LilycoveCity_MoveDeletersHouse_Text_18B71E',1507,['POKEMON','MOVE'],{windows:[0,1]}],
  ...[['18C75F',1550],['18C780',1551]].map(([id,line])=>
    ['LilycoveCity_DepartmentStoreRooftop.LilycoveCity_DepartmentStoreRooftop_Text_'+id,line,['ITEM'],{windows:[0,1]}]),
  ['MossdeepCity_House1.MossdeepCity_House1_Text_18D465',1583,['POKEMON']],
  ['MossdeepCity_House1.MossdeepCity_House1_Text_18D475',1584,['POKEBLOCK'],{windows:[0,1]}],
  ['MossdeepCity_House4.MossdeepCity_House4_Text_18E17E',1613,['LOCATION']],
  ['MossdeepCity_SpaceCenter_1F.MossdeepCity_SpaceCenter_1F_Text_18E214',1617,['COUNT']],
  ['MossdeepCity_GameCorner_1F.MossdeepCity_GameCorner_1F_Text_18E650',1628,['LINK_NAME'],{windows:[0,1]}],
  ...[['1903C9',1712],['1906BE',1719]].map(([id,line])=>
    ['SootopolisCity_House8.SootopolisCity_House8_Text_'+id,line,[null,'LINK_NAME','MEASUREMENT'],{windows:[0]}]),
  ['BattleTower_Lobby.BattleTower_Lobby_Text_19A506',2152,['TOWER_PRIZE'],{player:true}],
  ['BattleTower_BattleRoom.BattleTower_BattleRoom_Text_19AD09',2174,['COUNT']],
  ['Route113_GlassWorkshop.Route113_GlassWorkshop_Text_19E697',2375,['COUNT'],{windows:[{page:1,lastParagraph:2}]}],
  ['Route113_GlassWorkshop.Route113_GlassWorkshop_Text_19E7CD',2377,['ITEM']],
  ['Route113_GlassWorkshop.Route113_GlassWorkshop_Text_19E827',2379,['ITEM'],{windows:[0]}],
  ['Route113_GlassWorkshop.Route113_GlassWorkshop_Text_19E890',2380,['ITEM','COUNT'],{windows:[0,1,2,3]}],
  ['Route113_GlassWorkshop.Route113_GlassWorkshop_Text_19E9D7',2382,['ITEM']],
  ['Route119_WeatherInstitute_1F.Route119_WeatherInstitute_1F_Text_19ED22',2394,['LINK_NAME'],
    {unrenderedSlots:['LINK_NAME'],windows:[0,1]}],
  ['Route124_DivingTreasureHuntersHouse.Route124_DivingTreasureHuntersHouse_Text_19F5E0',2419,['ITEM','OLD_ITEM']],
  ...[['Text_ObtainedTheDecor',2451],['Text_NoRoomLeftForAnother',2452],['Text_TheDecorWasTransferredToThePC',2453]]
    .map(([id,line])=>['obtain_item.'+id,line,[null,'DECOR']]),
  ['event_scripts.UnknownString_81A0DD4',2460,['POKEMON',null,'TYPE']],
  ['event_scripts.fieldPoisonText_PokemonFainted',2478,['POKEMON'],{windows:[0]}],
  ['event_scripts.FallarborTown_House1_Text_1A1498',2490,['ITEM'],{player:true}],
  ['secret_base.SecretBase_Text_WantToRegisterSecretBase',2582,['LINK_NAME']],
  ['secret_base.SecretBase_Text_BattleTowerShield',2591,['COUNT','LINK_NAME']],
  ['secret_base.UnknownString_81A3C71',2595,['LOCATION'],{windows:[0,1]}],
  ['cable_club.OldaleTown_PokemonCenter_2F_Text_1A48DD',2605,['BERRY']],
  ['cable_club.UnknownString_81A4975',2608,['COUNT']],
  ['cable_club.OldaleTown_PokemonCenter_2F_Text_1A4B95',2618,['COUNT']],
  ['cable_club.OldaleTown_PokemonCenter_2F_Text_1A4BCC',2619,['COUNT']],
  ['cable_club.CableClub_LookAtTrainerCard1',2625,['LINK_NAME']],
  ['contest_hall.LinkContestRoom1_Text_1A6976',2659,[null,'CONTEST_CATEGORY'],
    {windows:[{page:0,scrollStarts:[1],lines:[0,2]},{page:0,scrollStarts:[2],lines:[1,3]}]}],
  ['contest_hall.LinkContestRoom1_Text_1A6A04',2660,['LINK_NAME','COUNT','POKEMON']],
  ['contest_hall.LinkContestRoom1_Text_1A6DAC',2671,['POKEMON'],{player:true}],
  ['gabby_and_ty.Route111_Text_1AC10A',2812,['EASY_CHAT'],{windows:[0],minimumFixed:5}],
  ['gabby_and_ty.gTVGabbyAndTyText1',2831,['LOCATION'],{player:true,windows:[1,3]}],
  ['gabby_and_ty.gTVGabbyAndTyText4',2834,['POKEMON','MOVE','SECOND_POKEMON'],{windows:[0,1,3,4]}],
  ['gabby_and_ty.gTVGabbyAndTyText5',2835,[],{player:true,windows:[2]}],
  ['gabby_and_ty.gTVGabbyAndTyText9',2839,['EASY_CHAT','POKEMON','SECOND_POKEMON'],{player:true,windows:[0,1]}],
  ['pokemon_news.gTVNewsText_EnergyGuru1',2840,['COUNT'],{windows:[{page:1,paragraph:2,scrollStarts:[1]}]}],
  ['pokemon_news.gTVNewsText_GameCorner1',2843,['COUNT'],{windows:[2]}],
  ['pokemon_news.gTVNewsText_LilycoveDepartment1',2846,['COUNT'],{windows:[2]}],
  ['trader.gTextTrader_ItemOnceBelongedTo',2859,['LINK_NAME'],{windows:[0,1]}],
  ['trader.gTextTrader_NoRoomForThis',2863,[null,'DECOR'],{windows:[0]}],
  ['trader.gTextTrader_SoWellTrade',2864,[null,'DECOR','SECOND_DECOR']],
  ['hipster.gTextHipster_HaveYouHeardAbout',3001,['EASY_CHAT'],{windows:[0]}],
  ['day_care.Route117_Text_1B2710',3035,['POKEMON']],
  ['day_care.Route117_Text_1B27E3',3040,['POKEMON','LINK_NAME','SECOND_POKEMON'],
    {windows:[{page:1,paragraph:0,lines:[1,3]}]}],
  ['day_care.Route117_Text_1B2897',3042,['POKEMON','SECOND_POKEMON']],
  ['day_care.Route117_PokemonDayCare_Text_1B296E',3046,['POKEMON'],{windows:[0,1]}],
  ['day_care.Route117_PokemonDayCare_Text_1B2ACC',3054,['POKEMON','LEVEL']],
  ['day_care.Route117_PokemonDayCare_Text_1B2B49',3057,['POKEMON','AMOUNT']],
  ['day_care.Route117_PokemonDayCare_Text_1B2B93',3059,['POKEMON'],{player:true}],
  ['pokeblocks.FallarborTown_ContestLobby_Text_1B733B',3209,['LINK_NAME']],
  ['pokeblocks.FallarborTown_ContestLobby_Text_1B7347',3210,['LINK_NAME','SECOND_LINK_NAME']],
  ['pokeblocks.FallarborTown_ContestLobby_Text_1B735A',3211,['LINK_NAME','SECOND_LINK_NAME','THIRD_LINK_NAME']],
  ['trainers.Route104_Text_1B842C',3315,['LINK_NAME']],
  ['safari_zone.UnknownString_81C3583',3226,['POKEBLOCK']],
  ['safari_zone.UnknownString_81C35A9',3227,['POKEBLOCK']],
  ['roulette.UnknownString_81C40DF',3257,['COUNT']],
  ['roulette.UnknownString_81C41BD',3264,['COUNT']],
  ['barboach.UnknownString_81C426C',4074,['POKEMON'],{windows:[0,{page:1,scrollStarts:[0],lines:[0,1]}]}],
  ['barboach.UnknownString_81C42CE',4075,['POKEMON'],{windows:[0,1]}],
  ['barboach.UnknownString_81C4360',4078,['POKEMON']],
  ['barboach.UnknownString_81C438C',4079,['POKEMON']],
  ['barboach.UnknownString_81C43C2',4080,['POKEMON'],
    {windows:[{page:0,scrollStarts:[0],lines:[0,1]}]}],
  ['barboach.UnknownString_81C4417',4081,['POKEMON','LINK_NAME','MEASUREMENT']],
  ...[['SoYouveSeenAndCaught',4084],['OnANationwideBasis',4106]].map(([id,line])=>
    ['pokedex_rating.gBirchDexRatingText_'+id,line,['COUNT','SECOND_COUNT'],{windows:[0,1]}]),
  ['lottery_corner.LilycoveCity_DepartmentStore_1F_Text_1C4CF6',4112,['ID_NUMBER'],{windows:[0]}],
  ...[['1C4D7D',4113],['1C4DD1',4114]].map(([id,line])=>
    ['lottery_corner.LilycoveCity_DepartmentStore_1F_Text_'+id,line,['POKEMON'],{windows:[0,{page:1,scrollStarts:[0,1]}]}]),
  ...[['1C4E4F',4116],['1C4E92',4117],['1C4ED8',4118]].map(([id,line])=>
    ['lottery_corner.LilycoveCity_DepartmentStore_1F_Text_'+id,line,['ITEM'],{windows:[{page:0,scrollStarts:[1],lines:[1,3]}]}]),
  ['lottery_corner.LilycoveCity_DepartmentStore_1F_Text_1C4F1C',4119,['ITEM'],
    {windows:[{page:1,paragraph:0,lines:[1,3]}]}],
  ['berries.Route104_PrettyPetalFlowerShop_Text_1C5F9D',4161,[],
    {player:true,honorific:true,unrenderedSlots:['KUN'],windows:[4]}],
];

const window=(page,paragraph=page,scroll,lines)=>({page,paragraph,...(scroll===undefined?{}:{scrollStarts:[scroll]}),lines});
const trends=[
  ['16B9CE',287,[1,window(3,3,1),window(4,4,1)]],
  ['16BB44',289,[3,4,6,7],['EASY_CHAT','NEW_TREND']],
  ['16BCA2',290,[0,window(1,1,1)],['EASY_CHAT','NEW_TREND']],
  ['16BD37',292,[1]],['16BD79',293,[window(0,0,1)],[null,'EASY_CHAT']],
].map(([id,line,windows,roles=['EASY_CHAT']])=>['DewfordTown.DewfordTown_Text_'+id,line,roles,{windows}]);
const trendHall=[
  ['1754C9',671,[0,1]],['175528',672,[0]],['17559E',673,[window(0,0,1)]],
  ['1755F9',674,[window(0,0,1),1],['EASY_CHAT','NEW_TREND']],
  ['17570D',677,[window(0,0,0,[0,2])]],['17574C',678,[1]],
  ['175779',679,[0,1,2,3]],['175842',680,[0,1,2,3]],
  ['1758C4',681,[0]],['1758E0',682,[0]],['1758FB',683,[0]],['175916',684,[0]],
  ['175935',685,[window(1,0)]],['1759A1',686,[window(0,1,1)]],
  ['175A5C',687,[window(0,0,1)]],['175AD9',688,[1]],['175B46',689,[window(1,0,1)]],
  ['175BA7',690,[window(1,1,1),window(3,2)]],['175C41',691,[1]],
  ['175CC2',692,[window(1,1,1),2]],['175D6B',693,[window(1,0)]],
  ['175DC3',694,[1]],['175EBE',696,[window(0,1,1)]],
].map(([id,line,windows,roles=['EASY_CHAT']])=>['DewfordTown_Hall.DewfordTown_Hall_Text_'+id,line,roles,{windows}]);

const news=[
  ['FallarborTown_ContestLobby_Text_1A70A5',2677,[null,'CONTEST_CATEGORY'],[3]],
  ['FallarborTown_ContestLobby_Text_1A7153',2678,[null,'CONTEST_CATEGORY'],[1]],
  ['gTVBravoTrainerText1',2681,['LINK_NAME','CONTEST_CATEGORY','CONTEST_RANK'],[window(1,2,0)]],
  ['gTVBravoTrainerText2',2682,['POKEMON','SECOND_POKEMON'],[0]],
  ['gTVBravoTrainerText3',2683,['LINK_NAME'],[window(0,0,undefined,[0,2])]],
  ['gTVBravoTrainerText8',2688,['LINK_NAME','POKEMON'],[0,1]],
  ['gTVBravoTrainerText9',2689,['POKEMON'],[0]],
  ['gTVBravoTrainerText4',2684,['LINK_NAME','EASY_CHAT','COUNT'],[window(3,2)]],
  ['gTVBravoTrainerText5',2685,['LINK_NAME','EASY_CHAT','COUNT'],[window(3,2)]],
  ['gTVBravoTrainerText6',2686,['LINK_NAME','CONTEST_CATEGORY','EASY_CHAT'],[window(0,0,0),window(3,2),window(4,3)]],
  ['gTVBravoTrainerBattleTowerText1',2699,['LINK_NAME','POKEMON'],[1,2]],
  ['gTVBravoTrainerBattleTowerText2',2700,['LEVEL','COUNT'],[window(0,0,0,[0,2])]],
  ['gTVBravoTrainerBattleTowerText3',2701,['LINK_NAME','COUNT'],[window(0,0,0,[0,2]),1,2]],
  ['gTVBravoTrainerBattleTowerText4',2702,['LINK_NAME','POKEMON'],[window(0,0,0,[0,3]),1]],
  ['gTVBravoTrainerBattleTowerText5',2703,['LINK_NAME','POKEMON'],[window(0,0,0),window(1,2)]],
  ['gTVBravoTrainerBattleTowerText13',2711,['EASY_CHAT','LINK_NAME','SECOND_LINK_NAME'],[0,1,window(2,2,0)]],
  ['gTVBravoTrainerBattleTowerText14',2712,['EASY_CHAT','LINK_NAME','SECOND_LINK_NAME'],[0,window(1,1,0),2]],
  ['gTVBravoTrainerBattleTowerText15',2713,['LINK_NAME','POKEMON'],[0,1]],
  ['SlateportCity_PokemonFanClub_Text_1A82F1',2714,['POKEMON','SECOND_POKEMON'],[1,2]],
  ['SlateportCity_PokemonFanClub_Text_1A8414',2716,['POKEMON'],[window(0,0,undefined,[0,1])]],
  ['SlateportCity_PokemonFanClub_Text_1A8470',2717,['POKEMON'],[0]],
  ['SlateportCity_PokemonFanClub_Text_1A84D5',2718,['POKEMON'],[0,1]],
  ['SlateportCity_PokemonFanClub_Text_1A8704',2723,['POKEMON'],[0,3]],
  ['SlateportCity_PokemonFanClub_Text_1A87CA',2724,['POKEMON'],[1]],
  ['SlateportCity_PokemonFanClub_Text_1A8818',2725,['POKEMON'],[1]],
  ['gTVFanClubText8',2738,['LINK_NAME',null,'COUNT'],[0,1]],
  ['gTVFanClubOpinionsText2',2727,['LINK_NAME','POKEMON','EASY_CHAT'],[window(0,0,0)]],
  ['gTVFanClubOpinionsText3',2728,['LINK_NAME','POKEMON','EASY_CHAT'],[window(0,0,0),window(3,2)]],
  ['gTVFanClubOpinionsText4',2729,['LINK_NAME','POKEMON','EASY_CHAT'],[window(0,0,0),window(3,4)]],
  ['gTVFanClubOpinionsText5',2730,['LINK_NAME',null,'EASY_CHAT'],[window(2,2,0)]],
  ['gTVFanClubText1',2731,['LINK_NAME','POKEMON'],[window(8,6),window(9,7,0,[0,2])]],
  ['gTVFanClubText5',2735,[null,null,'EASY_CHAT'],[window(0,0,0)]],
  ['gTVFanClubText6',2736,[null,null,'EASY_CHAT'],[0,1]],
  ['gTVFanClubText7',2737,[null,null,'EASY_CHAT'],[0,1]],
  ['gTVRecentHappeningsText1',2745,['LINK_NAME'],[window(2,3),window(3,4,0)]],
  ['gTVRecentHappeningsText2',2746,['LINK_NAME'],[window(0,1,0,[0,2])]],
  ['gTVRecentHappeningsText3',2747,[null,null,'EASY_CHAT'],[0]],
  ['gTVRecentHappeningsText4',2748,[null,null,'EASY_CHAT'],[window(0,0,0,[0,2])]],
  ['gTVRecentHappeningsText5',2749,[null,null,'EASY_CHAT'],[0]],
  ['gTVRecentHappeningsText6',2750,['LINK_NAME'],[0,window(1,1,0,[0,2])]],
  ['gTVPokemonOutbreakText',2751,['LOCATION','POKEMON'],[window(2,2,0),window(3,3,0),window(4,4,0)]],
  ['gTVNameRaterText1',2752,['LINK_NAME','POKEMON','SECOND_POKEMON'],[window(3,3,0)]],
  ['gTVNameRaterText3',2754,['LINK_NAME'],[0]],
  ['gTVNameRaterText10',2761,['POKEMON','NAME_GLYPH','SECOND_NAME_GLYPH'],[window(0,0,0)]],
  ['gTVNameRaterText11',2762,['POKEMON','NAME_GLYPH','SECOND_NAME_GLYPH'],[window(0,0,0),1]],
  ['gTVNameRaterText12',2763,['POKEMON','NAME_GLYPH','SECOND_NAME_GLYPH'],[window(0,0,0),1]],
  ['gTVNameRaterText19',2770,['POKEMON'],[1]],
  ['gTVFishingGuruAdviceText1',2771,['LINK_NAME','POKEMON','COUNT'],[1,2,4,5,window(8,8,0),window(10,11)]],
  ['gTVFishingGuruAdviceText2',2772,['LINK_NAME','POKEMON','COUNT'],[1,2,4,5,8]],
  ['gTVPokemonTodayFailedCaptureText1',2773,['LINK_NAME','POKEMON'],[window(2,3,1)]],
  ['gTVPokemonTodayFailedCaptureText2',2774,['LINK_NAME','LOCATION','POKEMON'],[0,window(3,3,0)]],
  ...[['gTVPokemonTodayFailedCaptureText3',2775],['gTVPokemonTodayFailedCaptureText4',2776]]
    .map(([id,line])=>[id,line,['LINK_NAME','COUNT'],[1,window(2,2,0)]]),
  ['gTVPokemonTodayFailedCaptureText5',2777,['LINK_NAME'],[window(1,2)]],
  ['gTVPokemonTodayFailedCaptureText6',2778,['LINK_NAME'],[4]],
  ['gTVPokemonTodayText1',2780,['LINK_NAME','POKEMON'],[window(2,3,1)]],
  ['gTVPokemonTodayText2',2781,['LINK_NAME','POKEMON','SECOND_POKEMON'],[0]],
  ['gTVPokemonTodayText3',2782,[null,'ITEM','COUNT'],[0,1]],
  ['gTVPokemonTodayText4',2783,['LINK_NAME','POKEMON'],[1]],
  ['gTVPokemonTodayText6',2785,['LINK_NAME','POKEMON'],[window(3,2)]],
  ['gTVPokemonTodayText7',2786,['LINK_NAME','POKEMON','SECOND_POKEMON'],[0,1]],
  ['gTVPokemonTodayText8',2787,[null,null,'POKEMON'],[0]],
  ['gTVPokemonTodayText9',2788,['POKEMON','SECOND_POKEMON'],[0,1]],
  ['gTVPokemonTodayText10',2789,['POKEMON','SECOND_POKEMON'],[window(0,0,0)]],
  ['gTVPokemonTodayText11',2790,[null,'POKEMON'],[0,1]],
  ['gTVSmartShopperText1',2792,[null,'LOCATION'],[3]],
  ['gTVSmartShopperText2',2793,['LINK_NAME','ITEM','COUNT'],[window(2,3),window(3,4)]],
  ['gTVSmartShopperText3',2794,['LINK_NAME','ITEM','COUNT'],[0,window(1,1,0),2]],
  ['gTVSmartShopperText4',2795,[null,'ITEM','COUNT'],[1]],
  ['gTVSmartShopperText5',2796,[null,'ITEM','COUNT'],[0]],
  ['gTVSmartShopperText6',2797,[null,'ITEM'],[window(0,0,0)]],
  ['gTVSmartShopperText7',2798,['LINK_NAME','ITEM','COUNT'],[window(0,0,0),1]],
  ['gTVSmartShopperText8',2799,[null,'ITEM','COUNT'],[0]],
  ['gTVSmartShopperText10',2801,['LINK_NAME','AMOUNT'],[window(0,0,1),2]],
  ['gTVSmartShopperText11',2802,['LINK_NAME'],[0]],
  ['gTVSmartShopperText12',2803,['LINK_NAME','ITEM'],[window(2,3),window(3,4),window(4,5,0),window(7,8),window(8,9)]],
  ['gTVSmartShopperText13',2804,['LINK_NAME'],[4]],
  ['gTVWorldOfMastersText1',2805,['LINK_NAME','COUNT','QUANTITY'],[2,3,4,5,6]],
  ['gTVWorldOfMastersText2',2806,['POKEMON'],[window(0,0,0,[0,2])]],
  ['gTVWorldOfMastersText3',2807,[null,'LOCATION','POKEMON'],[0]],
].map(([id,line,roles,windows])=>['tv.'+id,line,roles,{windows}]);

export const reviewedFieldTemplates=[...stories,...field,...news,...trends,...trendHall].map(([qid,line,roles,options])=>
  stringTemplate('rs.script.'+qid,line,roles,options));

const press=[printControls.button];
const bag=['bag_description','bag_prompt','pc_item_description'];
const ui=[
  ['strings.gOtherText_CantBeHeld',8895,['ITEM'],{types:bag}],
  ['strings.gOtherText_CantBeHeldHere',8896,['ITEM'],{types:bag}],
  ['strings.gOtherText_ThrewAwayItem',8903,['ITEM','QUANTITY'],{types:bag}],
  ['strings.gOtherText_OkayToThrowAwayPrompt',8904,['ITEM','QUANTITY'],{types:bag}],
  ['strings.gOtherText_Coins3',8910,['COUNT'],{types:bag,controls:press}],
  ['strings.gOtherText_UsedItem',8914,[null,'ITEM'],{player:true,types:['field_dialog',...bag],controls:press}],
  ['strings.gOtherText_UsedFlute',8916,[null,'ITEM'],{player:true,controls:press,windows:[0,1]}],
  ['strings.gOtherText_UsedRepel',8917,[null,'ITEM'],{player:true,controls:press,windows:[0,1]}],
  ['strings.gOtherText_SpaceForIsFull',8967,['ITEM'],{types:bag,controls:press}],
  ...[['CantBeSwitched',8990],['AlreadyBattle',8991],['AlreadySelected',8992],['NoEnergyLeft',8993]]
    .map(([id,line])=>['strings.gOtherText_'+id,line,['POKEMON'],{types:['party_recovery'],controls:press}]),
  ['strings.gOtherText_CantSwitchPokeWithYours',8994,['LINK_NAME'],{types:['party_recovery'],controls:press}],
  ['strings.gOtherText_OkayToDeleteFromRegistry',9083,['LINK_NAME']],
  ['strings.gSecretBaseText_NoMoreDecor',9108,['COUNT']],
  ['strings.gSecretBaseText_NoMoreDecor2.0',9109,['COUNT']],
  ['strings.gOtherText_WhatWillYouDoMail',9142,['LINK_NAME']],
  ['strings2.gOtherText_SentToPC',9656,['POKEMON'],{types:['field_dialog','party_recovery'],controls:press}],
  ['strings2.OtherText_PokeName',9659,['POKEMON'],{types:['field_dialog','party_recovery']}],
  ['strings2.gOtherText_TeachWhichMove',9696,['POKEMON'],{types:['party_recovery','party_short_prompt']}],
  ['strings2.gOtherText_TeachSpecificMove',9697,[null,'MOVE'],{types:['party_recovery','party_short_prompt']}],
  ['strings.gOtherText_WasRaised',9031,['POKEMON','PARTY_STAT'],{types:['party_recovery'],controls:press}],
  ['strings.gSecretBaseText_WillBeDiscarded',9113,['DECOR']],
  ['strings2.gOtherText_DeleteOlderMove',9699,['POKEMON','MOVE'],{types:['party_recovery'],windows:[0,1,2]}],
  ['strings2.gOtherText_PLink',9767,['COUNT'],{minimumFixed:5}],
];
export const reviewedUiTemplates=ui.map(([qid,line,roles,options])=>stringTemplate('rs.common.'+qid,line,roles,options));
