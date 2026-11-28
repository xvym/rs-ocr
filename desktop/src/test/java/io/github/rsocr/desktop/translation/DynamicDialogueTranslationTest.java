package io.github.rsocr.desktop.translation;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.rsocr.OcrEngine;
import io.github.rsocr.desktop.Presentation;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DynamicDialogueTranslationTest {
    private static final List<String> GAMES=List.of("ruby","sapphire","both");
    private static TranslationEngine engine;
    private record Sample(String type,String japanese,String chinese) {}

    @BeforeAll static void loadOriginals() throws Exception {
        engine=new TranslationEngine(new ObjectMapper());
    }

    private static TranslationEngine.Result lookup(String text,String type,String game) {
        return engine.lookup(VisibleUnits.split(text,List.of(type)).getFirst(),type,game);
    }

    @Test void multiHitMessageUsesTheVisibleCountAndOriginalWording() {
        for(var game:GAMES)for(var count:List.of("1","2","3","4","5","５")) {
            var result=lookup(count+"かい あたった！","battle_message",game);
            assertEquals("击中了"+count+"次！",result.chinese());
            assertEquals(List.of("rs.common.battle_strings.BattleText_HitMulti"),result.sourceQids());
            assertEquals(game.equals("both")?2:1,result.citations().stream().map(c->c.path("game").asText()).distinct().count());
        }
        for(var text:List.of("0かい あたった！","かい あたった！","Xかい あたった！"))
            assertNull(lookup(text,"battle_message","both").chinese(),text);
        assertNull(lookup("1かい あたった！","field_dialog","both").chinese());
    }

    @Test void reviewedScratchBuffersUseTheRoleAssignedByTheirOwnMessage() {
        var samples=List.of(
            new Sample("party_recovery","ジグザグマから\nタウリンを あずかりました！","从蛇纹熊那里\n取走了攻击增强剂。"),
            new Sample("battle_message","ピカチュウの ほろびの\nカウントが 0になった！","皮卡丘\n的灭亡计时变成0了！"),
            new Sample("battle_message","ピカチュウの\nでんこうせっかを ふうじこめた！","封住了皮卡丘的\n电光一闪！"),
            new Sample("field_dialog","12かいも\nレポートを かいた らしい！","这位训练家\n保存了12次游戏！"),
            new Sample("field_dialog","ABCは\nタウリンを もらった！","ABC获得了奖品\n攻击增强剂。"));
        for(var game:GAMES)for(var sample:samples) {
            var result=lookup(sample.japanese,sample.type,game);
            assertEquals(sample.chinese,result.chinese(),game+" "+sample.japanese);
            for(var binding:result.bindings())assertEquals(binding.raw(),sample.japanese.substring(binding.start(),binding.end()));
        }
        assertNull(lookup("ジグザグマから\nでんこうせっかを あずかりました！","party_recovery","both").chinese());
        assertNull(lookup("ピカチュウの\nタウリンを ふうじこめた！","battle_message","both").chinese());
    }

    @Test void sharedBattleWordingUsesOneOriginalInEveryVersion() {
        String raw="ピクニックガールの コズエが\nしょうぶを しかけてきた！";
        String encounter="あ！ やせいの\nピカチュウが とびだしてきた！";
        for(var game:GAMES) {
            assertEquals("野餐女孩 梢\n前来挑战了！",lookup(raw,"battle_message",game).chinese());
            assertEquals("野餐女孩 梢派出了\n蘑蘑菇！",
                lookup("ピクニックガールの コズエは\nキノココを くりだした！","battle_message",game).chinese());
            assertEquals("野生的皮卡丘跳出来了！",lookup(encounter,"battle_message",game).chinese());
        }
        var witnesses=lookup(encounter,"battle_message","sapphire").citations();
        assertTrue(witnesses.stream().anyMatch(c->c.path("game").asText().equals("ruby")&&
            c.path("quote").asText().equals("野生的[buffer2]跳出来了！")));
        assertTrue(witnesses.stream().anyMatch(c->c.path("game").asText().equals("sapphire")&&
            c.path("quote").asText().equals("野生的[buffer2]出现了！")));
    }

    @Test void nativeBattleEffectsDisambiguateIdenticalMessageShapes() {
        for(var game:GAMES) {
            assertEquals("力壮鸡使用利木果\n让身上的冰融化了！",
                lookup("ワカシャモは ナナシのみで\nこおりじょうたいが なおった！","battle_message",game).chinese());
            assertEquals("力壮鸡使用木子果\n治愈了它的冰冻！",
                lookup("ワカシャモは ラムのみで\nこおりじょうたいが なおった！","battle_message",game).chinese());
            assertEquals("我方的反射壁\n消失不见了！",
                lookup("みかたの リフレクターの\nこうかが きれた！","battle_message",game).chinese());
        }
        assertNull(lookup("ワカシャモは キズぐすりで\nこおりじょうたいが なおった！","battle_message","both").chinese());
        assertNull(lookup("みかたの でんこうせっかの\nこうかが きれた！","battle_message","both").chinese());
    }

    @Test void twoVisibleSpeciesUseTheOriginalDoubleBattleTemplate() {
        for(var game:GAMES) {
            var result=lookup("ゆけっ！ ピカチュウと キモリ！","battle_message",game);
            assertEquals("上吧！皮卡丘和\n木守宫！",result.chinese());
            assertEquals(List.of("rs.common.battle_strings.BattleText_SentOutDouble4"),result.sourceQids());
            assertEquals("上吧！皮卡丘！",lookup("ゆけっ！ ピカチュウ！","battle_message",game).chinese());
        }
    }

    @Test void moveTeachingUsesIndividuallyVerifiedPagesAndCurrentMoveNames() {
        var cases=List.of(
            new Sample("field_dialog","なかには かいりきが\nきろくされていた！","里面包含了\n怪力。"),
            new Sample("field_dialog","いわくだきを\nポケモンに おぼえさせますか？","要将碎岩教授给\n宝可梦吗？"),
            new Sample("party_recovery","しかし ラグラージは わざを 4つ\nおぼえるので せいいっぱいだ！","但是，巨沼怪最多只能\n学习四个招式。"),
            new Sample("party_recovery","ラグラージは マッドショットの\nつかいかたを きれいに わすれた！","巨沼怪忘记了泥巴射击。"),
            new Sample("party_recovery","ラグラージは あたらしく\nかいりきを おぼえた！","巨沼怪学会了\n怪力！"),
            new Sample("party_recovery","そして‥‥！","然后..."),
            new Sample("party_recovery","どの わざを\nわすれさせたい？","要忘记哪个招式呢？"));
        for(String game:GAMES)for(var sample:cases) {
            var result=lookup(sample.japanese,sample.type,game);
            assertEquals(sample.chinese,result.chinese(),sample.japanese+" "+game);
            assertEquals(game.equals("both")?2:1,result.citations().stream().map(c->c.path("game").asText()).distinct().count());
        }
        assertNull(lookup("なかには にせわざが\nきろくされていた！","field_dialog","both").chinese());
        assertNull(lookup("なかには かいりきが","field_dialog","both").chinese());
    }

    @Test void completeCurrentVariablesBindInEachVersionAndNeverReusePreviousValues() {
        var samples=List.of(
            new Sample("field_dialog","パパが すきそうな ばんぐみをやってる！\n"+"‥".repeat(19),"爸爸也许会喜欢这档节目。\n... ... ... ... ... ..."),
            new Sample("field_dialog","ママが すきそうな ばんぐみをやってる！\n"+"‥".repeat(19),"妈妈也许会喜欢这档节目。\n... ... ... ... ... ..."),
            new Sample("field_dialog","さきを いそがなきゃ！","该出发了！"),
            new Sample("field_dialog","キズぐすり を\nいくつ おかいあげに なりますか？","伤药吗？\n你想要多少个呢？"),
            new Sample("field_dialog","モンスターボールを ３コで\n６００円 おかいあげですか？","是３个精灵球吗？\n一共是$６００。"),
            new Sample("field_dialog","キズぐすり だね！\n300円 だけど かうかい？","是伤药吗？\n是$300。你想购买吗？"),
            new Sample("field_dialog","キズぐすり ですね！\n300円 だけど かいますか？","你想要伤药吗？\n价格是$300。可以吗？"),
            new Sample("field_dialog","キズぐすり を\nかいとるわけには いきません！","伤药？\n我可不能收购那个。"),
            new Sample("field_dialog","キズぐすり を\nいくつ うりますか？","伤药吗？\n你想出售多少个呢？"),
            new Sample("field_dialog","150円 で ひきとらせて いただきます\nよろしいですか？","那么，我退给您\n$150可以吗？"),
            new Sample("field_dialog","キズぐすり を わたして\n150円 うけとった！","交出了伤药\n并获得了$150。"),
            new Sample("field_dialog","ピカチュウは\nなみのりを つかった！","皮卡丘使出了冲浪！"),
            new Sample("field_dialog","ピカチュウ は\nいあいぎりを つかった！","皮卡丘使出了居合劈！"),
            new Sample("field_dialog","ピカチュウ は\nいわくだきを つかった！","皮卡丘使出了碎岩！"),
            new Sample("field_dialog","ピカチュウ は\nかいりきを はっきした！","皮卡丘使出了怪力！"),
            new Sample("field_dialog","ピカチュウの かいりきの おかげで\nいわを おせるように なった！","皮卡丘的怪力\n能把大石头推开了！"),
            new Sample("field_dialog","ピカチュウ は たきのぼりを つかった！","皮卡丘使出了攀瀑！"),
            new Sample("field_dialog","ピカチュウ は ダイビングを つかった！","皮卡丘使出了潜水！"),
            new Sample("battle_message","やったー！\nピカチュウを つかまえたぞ！","太好了！\n皮卡丘被收服了！"),
            new Sample("battle_message","つかまえた ピカチュウに\nニックネームを つけますか？","要给刚收服的皮卡丘\n起个昵称吗？"),
            new Sample("battle_message","ピカチュウは マユミの パソコンに\nてんそうされた！","已将皮卡丘\n传送至真由美的电脑里！"),
            new Sample("battle_prompt","ピカチュウは だれかの パソコンに\nてんそうされた！","已将皮卡丘\n传送至某人的电脑里！"));
        for(var game:GAMES)for(var sample:samples) {
            var result=lookup(sample.japanese,sample.type,game);
            assertEquals(sample.chinese,result.chinese(),sample.japanese+" "+game);
            assertEquals(sample.japanese,result.unit().raw());
            for(var binding:result.bindings())
                assertEquals(binding.raw(),sample.japanese.substring(binding.start(),binding.end()));
            assertEquals(game.equals("both")?2:1,result.citations().stream().map(c->c.path("game").asText()).distinct().count());
            for(var citation:result.citations())if(citation.path("id").asText().startsWith("desktop-dynamic:")) {
                var span=citation.path("span");
                assertEquals(citation.path("quote").asText(),
                    citation.path("chinese").asText().substring(span.get(0).asInt(),span.get(1).asInt()));
            }
        }
        for(String raw:List.of("まひなおしを 1コで\n円 おかいあげですか？","まひなおしを 1コで\n0円 おかいあげですか？",
                "まひなおしを 1コで 200円\nおかいあげですか？","ポチを 1コで\n200円 おかいあげですか？",
                "ピカチュウ は\nたいあたりを つかった！","にいさんが すきそうな ばんぐみをやってる！\n"+"‥".repeat(19)))
            assertNull(lookup(raw,"field_dialog","both").chinese(),raw);
        assertNull(lookup(samples.getLast().japanese,"field_dialog","both").chinese());
    }

    @Test void nativePrefixesAndHonorificsAreHandledByTheirRoles() {
        for(String game:GAMES) {
            var wild=lookup("やせいの ピカチュウは たおれた！","battle_message",game);
            assertEquals("野生的皮卡丘\n倒下了！",wild.chinese());
            assertTrue(wild.bindings().stream().flatMap(b->b.citations().stream()).anyMatch(c->c.path("qid").asText().endsWith("BattleText_Wild")));
            var foe=lookup("あいての へラクロスの\nすばやさが さがった！","battle_message",game);
            assertNotNull(foe.chinese());
            assertTrue(foe.chinese().contains("对手赫拉克罗斯"));
            assertTrue(foe.bindings().stream().flatMap(b->b.citations().stream()).anyMatch(c->c.path("qid").asText().endsWith("BattleText_Foe")));
            assertEquals("野生的ポチちゃん\n倒下了！",lookup("やせいの ポチちゃんは たおれた！","battle_message",game).chinese());
            for(String address:List.of("ちゃん","くん")) {
                var result=lookup("こころの なかでは きっと\nABC"+address+"の こと","field_dialog",game);
                assertNotNull(result.chinese());
                assertTrue(result.chinese().endsWith("ABC。"));
                assertTrue(result.bindings().stream().anyMatch(b->b.sourceSlot().equals("KUN")&&b.raw().equals(address)&&b.value().isEmpty()));
            }
        }
    }

    @Test void nativeWindowsSelectOriginalPagesAndBindCurrentValues() {
        var samples=List.of(
            new Sample("boot_dialog","でんちぎれの ために\nとけいが うごかなくなりました","RTC电池电量已耗尽。"),
            new Sample("field_dialog","ここは 102ばん どうろ\n→ コトキタウン","102号道路\n→古玫镇"),
            new Sample("field_dialog","ここは 103ばん どうろ\n↓ コトキタウン","103号道路\n↓古玫镇"),
            new Sample("bag_description","キズぐすり を\n2コ あずけました","存放了2个\n伤药。"),
            new Sample("bag_description","パソコンへ\nもどります","回到\n电脑中。"),
            new Sample("pc_item_description","モンスターボール を\n3コ ひきだしました","取走了3个\n精灵球。"),
            new Sample("pc_item_list","やめる","取消"),
            new Sample("party_recovery","4つの ことばを くみあわせて\nプロフィールを つくろう！","通过组合四条短语\n来创建个人资料。"),
            new Sample("battle_message","キモリは\nレベル8 に あがった！","木守宫\n上升到了等级8！"),
            new Sample("battle_message","うわっ！ すごい すごい！\nABCちゃん つよい じゃない！","哇！太棒了！\nABC，你相当厉害呢！"),
            new Sample("battle_message","ああ まけた‥‥\nもっと そだてておけば よかったよ","啊啊，我输了...\n我还要再多练练啊..."),
            new Sample("battle_prompt","かてると おもったから\nこえを かけたのに！","我刚才主动叫住你，\n是因为我觉得自己能赢..."),
            new Sample("field_dialog","うちにも あなたと おなじ としごろの\nむすこが いるのよ！","我家的儿子\n也和你差不多大。"),
            new Sample("field_dialog","「あたらしい おともだちが できる！」\nなんて とても たのしみに してたのよ","特别喜欢交朋友。"),
            new Sample("field_dialog","2かいの へやに いると おもうわ！","这会儿\n应该在楼上吧。"),
            new Sample("field_dialog","ニックネームを つけて たいせつに\nそだてて るんだって！","得到了\n很好的关爱呢！"),
            new Sample("field_dialog","ABCは\nミズゴロウを もらった！","ABC获得了水跃鱼！"),
            new Sample("field_dialog","ママ『ABC！ ABC！\nオダマキはかせに あいさつ した？","妈妈：ABC！ABC！\n你跟小田卷博士打过招呼了吗？"),
            new Sample("field_dialog","あなたが じぶんの ポケモンを\nもつように なった だなんて‥‥","真没想到，你现在也有了\n属于自己的宝可梦..."),
            new Sample("field_dialog","もつように なった だなんて‥‥\nパパが しったら おおよろこび するわよ！","你爸爸一定会非常高兴的。"));
        for(var game:GAMES)for(var sample:samples) {
            var result=lookup(sample.japanese,sample.type,game);
            assertEquals(sample.chinese,result.chinese(),sample.japanese+" "+game);
            assertEquals(game.equals("both")?2:1,result.citations().stream().map(c->c.path("game").asText()).distinct().count());
            for(var citation:result.citations()) {
                var span=citation.path("span");
                assertEquals(citation.path("quote").asText(),
                    citation.path("chinese").asText().substring(span.get(0).asInt(),span.get(1).asInt()));
            }
        }
        for(var invalid:List.of("キモリは\nレベル101 に あがった！","キモリは レベル8 に あがった！"))
            assertNull(lookup(invalid,"battle_message","both").chinese(),invalid);
        assertNull(lookup("ここは 102ばん どうろ\n↓ コトキタウン","field_dialog","both").chinese());
        assertNull(lookup("ママ『ABC！ DEF！\nオダマキはかせに あいさつ した？","field_dialog","both").chinese());
        assertNull(lookup("2かいの へやに いると","field_dialog","both").chinese());
        assertNull(lookup("ニックネームを つけて たいせつに","field_dialog","both").chinese());
        assertEquals("我家女儿\n这会儿应该在楼上吧。",
            lookup("むすめなら\n2かいの へやに いると おもうわ！","field_dialog","both").chinese());
    }

    @Test void berryTreeUsesTheCurrentBerryAndQuantityAcrossNativeStages() {
        var samples=List.of(
            new Sample("field_dialog","オレンのみが 2こ できてる！","是2颗橙橙果！"),
            new Sample("field_dialog","モモンのみを とりますか？","你想要摘下桃桃果吗？"),
            new Sample("field_dialog","XYZは オレンのみを 3こ とった！","XYZ摘下了3颗橙橙果。"),
            new Sample("field_dialog","つちは もとの ふかふかに もどった！","土壤回到了松松软软的状态。"),
            new Sample("field_dialog","ABCは ふかふかの つちに\nモモンのみを うめた！","ABC在松松软软的土壤里\n种下了一颗桃桃果。"),
            new Sample("field_dialog","モモンの はなが かわいく さいてる！","桃桃果开出的花\n真可爱。"));
        for(var game:GAMES)for(var sample:samples) {
            var result=lookup(sample.japanese,sample.type,game);
            assertEquals(sample.chinese,result.chinese(),sample.japanese+" "+game);
            for(var binding:result.bindings())
                assertEquals(binding.raw(),sample.japanese.substring(binding.start(),binding.end()));
        }
        for(var raw:List.of("オレンが 2こ できてる！","オレンのみが 0こ できてる！","キズぐすりのみを とりますか？",
                "モモンの はなが こわく さいてる！"))
            assertNull(lookup(raw,"field_dialog","both").chinese(),raw);
    }

    @Test void nativeTemplatesKeepSpeciesItemsMovesAndTrainerNamesDistinct() {
        for(String game:GAMES) {
            var gift=lookup("ミツルは\nモンスターボールを もらった！","field_dialog",game);
            assertEquals("满充获得了精灵球！",gift.chinese());
            assertTrue(gift.sourceQids().stream().allMatch(qid->qid.endsWith("Text_17A0EB")));
            assertNull(lookup("ABCは\nモンスターボールを もらった！","field_dialog",game).chinese());
            assertNull(lookup("ABCは\nピカチュウを もらった！","field_dialog",game).chinese());
            assertEquals("ABC发现了伤药！",lookup("ABCは キズぐすりを\nみつけた！","field_dialog",game).chinese());
            assertEquals("对手蛇纹熊使用全复药\n恢复了健康！",
                lookup("あいての ジグザグマは かいふくのくすりで\nたいりょくを かいふくした！","battle_message",game).chinese());
            assertEquals("木守宫学会了\n电光一闪！",lookup("キモリは\nでんこうせっかを おぼえた！","battle_message",game).chinese());
            assertNull(lookup("キモリは\nキズぐすりを おぼえた！","battle_message",game).chinese());
            assertEquals("短裤小子 勇\n前来挑战了！",lookup("たんぱんこぞうの イサムが\nしょうぶを しかけてきた！","battle_message",game).chinese());
            assertEquals("为什么我赢不了？",lookup("どうして かてないんだ‥‥！？","battle_message",game).chinese());
            assertEquals("看到了吗？\n这就是橙华市的道馆。",lookup("ほら ここが トウカシティの ジムさ！","field_dialog",game).chinese());
        }
    }

    @Test void previousTailReleasesOnlyTheReviewedRowForTheCurrentChinese() {
        String top="ふなのりの ハギろうじん",bottom="ピーコちゃんの ために カイナに いって",raw=top+"\n"+bottom;
        var region=new OcrEngine.Region(List.of("field_dialog"),"dialogue_jp",new int[]{8,112,224,48},1,raw,"recognized",List.of());
        var panel=new Presentation.Panel("field_dialog","对白",new Presentation.Box(8,112,224,48),null,0,raw,"recognized",
            List.of(new Presentation.Run(32,120,160,16,top,false),new Presentation.Run(32,136,160,16,bottom,false)),List.of());
        var logic=new TranslationPresentation();
        var session=new TranslationSession(engine);
        var result=logic.apply(List.of(panel),session.translate(List.of(region))).getFirst();
        assertTrue(result.runs().isEmpty());
        assertEquals(raw,result.raw());
        assertEquals(32,result.translations().getFirst().box().height());

        var waiting=new TranslationEngine.Result(new VisibleUnits.Unit(top+"\n",0,top.length()+1,top+"\n",null,List.of()),
            top+"\n",null,"retained_japanese","original_dialogue_scroll_context_required",null,List.of(),List.of(),List.of());
        var frame=session.translate(List.of(region));
        var lower=frame.regions().getFirst().units().getLast();
        var uncertain=new TranslationSession.Frame(frame.game(),List.of(new TranslationSession.RegionResult("field_dialog",raw,List.of(waiting,lower))),
            frame.player(),frame.manualPlayer(),frame.automaticPlayer(),frame.resourceVersion());
        var preserved=logic.apply(List.of(panel),uncertain).getFirst();
        assertEquals(List.of(panel.runs().getFirst()),preserved.runs());
        assertEquals(16,preserved.translations().getFirst().box().height());
    }
}
