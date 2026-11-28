package io.github.rsocr.desktop.translation;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.rsocr.OcrEngine;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.StreamSupport;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class DialogueWindowTranslationTest {
    private static TranslationEngine engine;
    private static final String LETTER="てがみが ある！", PAUSE="‥‥ ‥‥ ‥‥ ‥‥";

    @BeforeAll static void loadOriginals() throws Exception {
        engine=new TranslationEngine(new ObjectMapper());
    }

    private static OcrEngine.Region field(String text,String status) {
        return new OcrEngine.Region(List.of("field_dialog"),"dialogue_jp",new int[]{8,112,224,48},1,text,status,List.of());
    }

    private static List<String> translated(TranslationSession session,String japanese) {
        return session.translate(List.of(field(japanese,"recognized"))).regions().getFirst().units().stream()
                .filter(TranslationEngine.Result::translated).map(TranslationEngine.Result::chinese).toList();
    }

    @Test void sharedDialogueWindowKeepsBothOriginalSpans() throws Exception {
        String raw="ありゃ？\nきみ もちもの いっぱいだね";
        var session=new TranslationSession(engine);
        assertTrue(translated(session,raw).isEmpty());
        try(var input=getClass().getResourceAsStream("/translation/runtime.json")) {
            var sources=new ObjectMapper().readTree(input).path("dialogueWindows");
            String qid="rs.script.SootopolisCity_House8.SootopolisCity_House8_Text_1905C1";
            var source=StreamSupport.stream(sources.spliterator(),false).filter(row->row.path("qid").asText().equals(qid)&&
                row.path("game").asText().equals("sapphire")).findFirst().orElseThrow();
            var part=source.path("windows").get(0).path("parts").get(0);
            var result=engine.dialoguePart(raw,0,raw.length(),source,part,List.of(),null,Map.of());
            assertEquals("哎呀，看来你的包包\n已经满了。",result.chinese());
            assertEquals(List.of(qid),result.sourceQids());
            assertTrue(result.citations().stream().anyMatch(c->c.path("game").asText().equals("sapphire")&&
                c.path("quote").asText().contains("看来你包包")));
            assertTrue(result.citations().stream().anyMatch(c->c.path("game").asText().equals("ruby")&&
                c.path("quote").asText().contains("看来你的包包")));
        }
    }

    @Test void sharedDialogueStillUsesTheTeamOfTheSelectedGame() {
        String raw="「げんち しゅうごう」 そして\n「げんち かいさん」 なんだぜ！";
        var session=new TranslationSession(engine);
        assertTrue(translated(session,raw).isEmpty());
        session.configure("ruby","");
        translated(session,"おれたち マグマだんの ポリシーは\n「げんち しゅうごう」 そして");
        assertEquals(List.of("熔岩队的方针\n是在行动地点集合和解散。"),translated(session,raw));
        session.configure("sapphire","");
        translated(session,"おれたち アクアだんの ポリシーは\n「げんち しゅうごう」 そして");
        assertEquals(List.of("海洋队的方针\n是在行动地点集合和解散。"),translated(session,raw));
        session.configure("both","");
        assertTrue(translated(session,raw).isEmpty());
    }

    @Test void verifiedDialogueSequenceChoosesTheOriginalWithoutLeakingAcrossScenes() {
        var session=new TranslationSession(engine);
        String farewell="それでは また おこしください";
        assertTrue(translated(session,farewell).isEmpty());
        translated(session,"ポケモン つうしん クラブ\nコロシアム に ようこそ");
        translated(session,"こちらでは ともだちと\nポケモンの たいせんが たのしめます");
        translated(session,"たいせんを しますか？");
        var result=session.translate(List.of(field(farewell,"recognized"))).regions().getFirst().units().getFirst();
        assertEquals("欢迎再次光临。",result.chinese());
        assertEquals(List.of("rs.script.cable_club.OldaleTown_PokemonCenter_2F_Text_1A4B59"),result.sourceQids());
        session.translate(List.of());
        assertTrue(translated(session,farewell).isEmpty());
    }

    @Test void openingUsesTheIntroScriptAndCanResolveTheEnteredName() {
        var session=new TranslationSession(engine);
        var lines=List.of("ポケットモンスター\n‥‥すなわち ポケモン","なまえも おしえて くれるかい！","Xvくん だね？","‥‥そうか！");
        var expected=List.of("“精灵宝可梦”...\n也就是宝可梦。","好的。\n你叫什么名字？","原来是Xv啊？","啊，原来是这样！");
        for(int index=0;index<lines.size();index++) {
            var region=new OcrEngine.Region(List.of("intro_dialog"),"intro_jp",new int[]{8,112,224,48},1,lines.get(index),"recognized",List.of());
            var result=session.translate(List.of(region)).regions().getFirst().units().getFirst();
            assertEquals(expected.get(index),result.chinese());
            assertTrue(result.sourceQids().stream().allMatch(qid->qid.startsWith("rs.script.birch_speech.")));
        }
    }

    @Test void scrollShowsOnlyIndependentlyVisibleOriginalUnits() {
        for(String game:List.of("ruby","sapphire","both")) {
            var session=new TranslationSession(engine);session.configure(game,"");
            assertEquals(List.of("火山口造就的圆形夜空..."),translated(session,"かざんの かこう という\nわっかに かこまれた まるい よぞら"));
            String stars="在那一轮夜空中，\n星星在一闪一闪地眨着眼睛，\n仿佛有生命一般...";
            assertEquals(List.of(stars),translated(session,"その なかでは たくさんの ほしが\nいきている みたいに またたくの‥‥"));
            assertEquals(List.of(stars,"这是我最喜欢的景色。"),translated(session,"いきている みたいに またたくの‥‥\nわたしが いちばん すきな けしき"));
            assertTrue(translated(session,"その なかでは たくさんの ほしが").isEmpty());
        }
    }

    @Test void sharedShortWindowsRequireObservedContinuityAndBindOnlyVisibleNames() {
        var session=new TranslationSession(engine);
        assertTrue(translated(session,PAUSE).isEmpty());
        assertTrue(translated(session,"ABCくんへ").isEmpty());
        assertEquals(List.of("这里有一封信。"),translated(session,LETTER));
        session.translate(List.of(field("","pending")));
        assertEquals(List.of("... ... ... ... ... ..."),translated(session,PAUSE));
        assertEquals(List.of("致ABC："),translated(session,"ABCくんへ"));
        assertEquals(List.of("我决定进行一段自我发现的探索，\n并在旅途中磨炼。"),
                translated(session,"ボクは おもうことが あって\nしばらく しゅぎょうを つづける"));
        assertEquals(List.of("希望有朝一日我们能再会。","兹伏奇·大吾"),
                translated(session,"では また いつか あおう！\nツワブキ ダイゴより"));

        translated(session,LETTER);
        session.translate(List.of());
        assertTrue(translated(session,PAUSE).isEmpty());
        translated(session,LETTER);
        session.resetLayout();
        assertTrue(translated(session,PAUSE).isEmpty());
        translated(session,LETTER);
        session.configure("sapphire","");
        assertTrue(translated(session,PAUSE).isEmpty());
    }

    @Test void independentOriginalAnchorsGeneralizeAcrossRecordsWithoutPublishingTheNextPage() {
        String question="そーいうのを えーと‥‥\nなんて いったっけ かな‥‥";
        for(String game:List.of("both","ruby","sapphire")) {
            var session=new TranslationSession(engine);session.configure(game,"");
            assertEquals(List.of("它被称为，呃...\n现在是怎么叫的来着..."),translated(session,question));
            assertTrue(translated(session,question.lines().findFirst().orElseThrow()).isEmpty());
            assertEquals(List.of("宝可梦训练家学校！"),translated(session,"ぽけもん とれーなーず すくーる かぁ！"));
        }
    }

    @Test void newReportExposesOnlyTheCurrentRowsOfTheScrollingNpc() {
        var session=new TranslationSession(engine);
        assertEquals(List.of("好吧，不管怎样。","如果你要参加华丽大赛，"),
                translated(session,"まあ いいわ\nあなた コンテストに でるのなら"));
        assertEquals(List.of("如果你要参加华丽大赛，","那就试试这个招式吧。"),
                translated(session,"あなた コンテストに でるのなら\nこの わざマシンは いかが？"));
    }

    @Test void aUniqueOpeningCanShowTheReviewedThreeLineSentence() {
        String start="どんどん かちぬくには\nもっと たくさん ポケモンを";
        String end="もっと たくさん ポケモンを\nつかまえないと いけない みたいね！";
        String expected="为了能一直赢下去，看来我\n必须去捕捉更多宝可梦才好。";
        for(String game:List.of("ruby","sapphire","both")) {
            var session=new TranslationSession(engine);session.configure(game,"");
            assertTrue(translated(session,end).isEmpty());
            var first=session.translate(List.of(field(start,"recognized"))).regions().getFirst().units().getFirst();
            assertEquals("reviewed_original_dialogue_early_span",first.reason());
            assertEquals(expected,first.chinese());
            assertFalse(first.citations().getFirst().path("earlyDialogueProof").asText().isEmpty());
            assertEquals(List.of(expected),translated(session,end));
            translated(session,start);
            session.translate(List.of());
            assertTrue(translated(session,end).isEmpty());
        }
    }

    @Test void confirmedOpeningCanShowTheOriginalClauseWithoutGuessingAnAddress() {
        String opening="で でね\nおとうさん‥‥ オダマキはかせ から";
        String continuation="おとうさん‥‥ オダマキはかせ から\nXYZくんの おなはし きいて";
        String quote="我...\n我从爸爸小田卷博士那里\n听说过你，";
        String unnamed=quote.substring(0,quote.length()-1);
        for(String game:List.of("ruby","sapphire","both")) {
            var session=new TranslationSession(engine);
            session.configure(game,"");
            assertEquals(List.of(unnamed),translated(session,opening));

            session.configure(game,"ABC");
            var frame=session.translate(List.of(field(opening,"recognized")));
            var result=frame.regions().getFirst().units().getFirst();
            assertEquals(quote+"ABC。",result.chinese());
            assertEquals(opening,result.unit().raw());
            assertEquals("",frame.automaticPlayer());
            var name=result.bindings().stream().filter(b->b.sourceSlot().equals("PLAYER")).findFirst().orElseThrow();
            assertEquals("manual",name.identitySource());
            assertEquals(-1,name.start());
            assertEquals(game.equals("both")?2:1,result.citations().size());

            session.configure(game,"DEF");
            assertEquals(List.of(quote+"DEF。"),translated(session,opening));
            session.configure(game,"");
            assertEquals(List.of(unnamed),translated(session,opening));

            session.configure(game,"ABC");
            assertEquals(List.of(quote+"XYZ。"),translated(session,continuation));
            session.configure(game,"DEF");
            assertEquals(List.of(quote+"XYZ。"),translated(session,continuation));
            session.configure(game,"");
            assertEquals(List.of(unnamed),translated(session,opening),"A previously read name cannot fill the reviewed manual slot.");
        }
    }

    @Test void earlyEggAndPoisonDialogueKeepTheSameOriginalThroughTheScroll() {
        record Window(String opening,String completion,String expected) {}
        var windows=List.of(
            new Window("タマゴを かえそうと おもって\nすなぶろに いれて あたためていたが",
                "すなぶろに いれて あたためていたが\nそれだけ じゃあ だめらしいの‥‥",
                "我本来想把它埋在\n温泉旁的热沙子里来孵化。但这样\n好像还不够..."),
            new Window("ポケモン どくを くらったまま\nあるいていると たいりょく なくなって",
                "あるいていると たいりょく なくなって\nたおれちゃうから もっておくと いいよ！",
                "如果你带着中毒的宝可梦走动，\n它会因中毒流失体力直到倒下。\n带上一些解毒药吧。"));
        for(String game:List.of("ruby","sapphire","both"))for(var window:windows) {
            var session=new TranslationSession(engine);session.configure(game,"");
            assertTrue(translated(session,window.opening().lines().findFirst().orElseThrow()).isEmpty());
            assertEquals(List.of(window.expected()),translated(session,window.opening()));
            assertEquals(List.of(window.expected()),translated(session,window.completion()));
        }
    }

    private static TranslationEngine.Result intro(TranslationSession session,String raw) {
        var region=new OcrEngine.Region(List.of("intro_dialog"),"diagnostic",new int[]{8,112,224,48},1,raw,"recognized",List.of());
        return session.translate(List.of(region)).regions().getFirst().units().getFirst();
    }

    @Test void birchReorderedFragmentUsesOnlyTheMatchingOriginalWords() {
        var result=intro(new TranslationSession(engine),"いっしょに くらして いるんだ！");
        assertEquals("人类与宝可梦共同生活",result.chinese());
        assertEquals("reviewed_original_reordered_dialogue_fragment",result.reason());
        for(var citation:result.citations()) {
            var span=citation.path("span");
            assertEquals(result.chinese(),citation.path("chinese").asText().substring(span.get(0).asInt(),span.get(1).asInt()));
        }
    }

    @Test void birchReusesOnlyAnIntroConfirmationFromTheCurrentSession() {
        String opening="きみが こんど わたしの すむ まち\nミシロタウンに ひっこして くる";
        String end="ミシロタウンに ひっこして くる\nXYZくん だったのか！";
        String format="你就是即将搬到我家乡\n未白镇的%s吧！\n我明白了！";
        for(String game:List.of("ruby","sapphire","both")) {
            var session=new TranslationSession(engine);session.configure(game,"");
            var otherGreeting=session.translate(List.of(field("あなたが ABCくん‥‥\nそうか きょう ひっこし だったんだ‥‥","recognized")));
            assertEquals("ABC",otherGreeting.automaticPlayer());
            assertEquals("original_dialogue_player_required",intro(session,opening).reason());
            assertEquals("原来是ABC啊？",intro(session,"ABCくん だね？").chinese());
            session.translate(List.of());
            var early=intro(session,opening);
            assertEquals(format.formatted("ABC"),early.chinese());
            assertTrue(early.bindings().stream().anyMatch(b->b.sourceSlot().equals("PLAYER")&&b.identitySource().equals("intro_name_confirmation")));
            assertEquals(format.formatted("XYZ"),intro(session,end).chinese());
            intro(session,"なまえも おしえて くれるかい！");
            assertNull(intro(session,opening).chinese());
            intro(session,"ABCくん だね？");
            session.reset();
            assertNull(intro(session,opening).chinese());
        }
    }

    @Test void reviewedManualNameWindowsWorkAcrossFieldAndIntroWithoutLeakingIntoOtherOpenings() {
        record Sample(String type,String opening,String continuation,String withManual,String withVisible,String withoutManual) {}
        var samples=List.of(
            new Sample("field_dialog","おじさん『なるほど ミツルくんが\nポケモンを つかまえるのを",
                "ポケモンを つかまえるのを\nみまもって くれたのは XYZくん！",
                "叔叔：ABC，我想起来了，\n满充收服宝可梦的时候，\n在一旁关照他的就是你吧。",
                "叔叔：XYZ，我想起来了，\n满充收服宝可梦的时候，\n在一旁关照他的就是你吧。",null),
            new Sample("field_dialog","そうだな ジムバッジを\n4つ あつめられたら そのときは",
                "4つ あつめられたら そのときは\nXYZと しょうぶ しよう！",
                "ABC，等你拿到四枚\n道馆徽章，再和我对战吧。","XYZ，等你拿到四枚\n道馆徽章，再和我对战吧。",
                "等你拿到四枚\n道馆徽章，"),
            new Sample("intro_dialog","きみが こんど わたしの すむ まち\nミシロタウンに ひっこして くる",
                "ミシロタウンに ひっこして くる\nXYZくん だったのか！",
                "你就是即将搬到我家乡\n未白镇的ABC吧！\n我明白了！","你就是即将搬到我家乡\n未白镇的XYZ吧！\n我明白了！",null));
        for(var game:List.of("both","ruby","sapphire"))for(var sample:samples) {
            var start=new OcrEngine.Region(List.of(sample.type()),"diagnostic",new int[]{8,112,224,48},1,
                sample.opening(),"recognized",List.of());
            var end=new OcrEngine.Region(List.of(sample.type()),"diagnostic",new int[]{8,112,224,48},1,
                sample.continuation(),"recognized",List.of());
            var session=new TranslationSession(engine);
            session.configure(game,"");
            assertEquals(sample.withoutManual(),session.translate(List.of(start)).regions().getFirst().units().getFirst().chinese());
            session.configure(game,"ABC");
            var early=session.translate(List.of(start)).regions().getFirst().units().getFirst();
            assertEquals(sample.withManual(),early.chinese(),sample.opening());
            assertTrue(early.bindings().stream().anyMatch(b->b.sourceSlot().equals("PLAYER")&&b.identitySource().equals("manual")));
            assertEquals(sample.withVisible(),session.translate(List.of(end)).regions().getFirst().units().getFirst().chinese());
        }
    }

    @Test void reviewedOpeningFragmentsStayWithinTheCurrentTutorialOrGymWindow() {
        record Window(String japanese,List<String> expected) {}
        var windows=List.of(
            new Window("えらべる ことばは\nすごく たくさん あるから",List.of("有很多文本片段可供你使用。")),
            new Window("グループを えらんで‥‥\nそのあとに えらんだ グループの",List.of("首先选择\n要显示的文本片段组，")),
            new Window("そのあとに えらんだ グループの\nことばが いくつも でてくるから",List.of("来查看选择的列表。")),
            new Window("ことばが いくつも でてくるから\nそこから すきな ことばを",List.of("来查看选择的列表。","然后，挑选你想要的选项。")),
            new Window("パパ『うむ‥‥\nモンスターボールは あげるから",List.of("爸爸：嗯。我再给你\n一个精灵球。")));
        for(String game:List.of("both","ruby","sapphire")) {
            var sequential=new TranslationSession(engine);sequential.configure(game,"");
            for(var window:windows) {
                var isolated=new TranslationSession(engine);isolated.configure(game,"");
                assertEquals(window.expected(),translated(isolated,window.japanese()),window.japanese());
                assertEquals(window.expected(),translated(sequential,window.japanese()),window.japanese());
            }
            assertEquals(List.of("爸爸：嗯。我再给你\n一个精灵球。去吧！"),
                translated(sequential,"モンスターボールは あげるから\nがんばって みなさい！"));
            assertTrue(translated(new TranslationSession(engine),"パパ『うむ‥‥").isEmpty());
        }
    }

    @Test void theShortHouseDialogueNeedsCurrentSceneEvidenceOrObservedContinuity() throws Exception {
        var shortLine=List.of(field("あぁ‥‥","recognized"));
        assertNull(new TranslationSession(engine).translate(shortLine).regions().getFirst().units().getFirst().chinese());
        var house=Path.of("../bugreport/case-20261118-222828-852-12410985805266373254/normalized.png");
        var gym=Path.of("../bugreport/case-20261118-222913-037-2046003094381869637/normalized.png");
        assumeTrue(Files.isRegularFile(house)&&Files.isRegularFile(gym),"Saved F1 scenes are local fixtures.");
        var room=ImageIO.read(house.toFile());
        var otherScene=ImageIO.read(gym.toFile());
        var shifted=new BufferedImage(room.getWidth(),room.getHeight(),BufferedImage.TYPE_INT_RGB);
        var graphics=shifted.createGraphics();
        graphics.drawImage(room,16,8,null);
        graphics.dispose();
        var topCropped=new BufferedImage(room.getWidth(),room.getHeight(),BufferedImage.TYPE_INT_RGB);
        var croppedGraphics=topCropped.createGraphics();
        croppedGraphics.drawImage(room,0,-32,null);
        croppedGraphics.dispose();
        for(String game:List.of("both","ruby","sapphire")) {
            var session=new TranslationSession(engine);session.configure(game,"");
            for(var image:List.of(room,shifted,topCropped)) {
                var result=session.translate(shortLine,image).regions().getFirst().units().getFirst();
                assertEquals("唉...",result.chinese());
                assertTrue(result.citations().stream().allMatch(c->c.path("observedScene").asText().equals("PETALBURG_HOUSE_1")));
            }
            assertNull(session.translate(shortLine,otherScene).regions().getFirst().units().getFirst().chinese());
            assertEquals("唉...",session.translate(shortLine,room).regions().getFirst().units().getFirst().chinese());
            assertNull(session.translate(shortLine).regions().getFirst().units().getFirst().chinese());
        }
    }

    @Test void aCompleteIndependentScrollUnitUsesItsOwnVisibleRows() {
        var session=new TranslationSession(engine);
        String first="はまべの こやに すんでいる\nふなのりの ハギろうじん";
        String middle="ふなのりの ハギろうじん\nピーコちゃんの ために カイナに いって";
        String last="ピーコちゃんの ために カイナに いって\nかいもの するんだってさ";
        assertEquals(List.of("老水手哈奇老人\n住在海边的小屋里。"),translated(session,first));
        assertEquals(List.of("他说他要去凯那市\n为他的宝贝小皮买东西。"),translated(session,last));
        assertEquals(List.of("老水手哈奇老人\n住在海边的小屋里。"),translated(session,first));
        var middleResults=session.translate(List.of(field(middle,"recognized"))).regions().getFirst().units();
        assertEquals(List.of("他说他要去凯那市\n为他的宝贝小皮买东西。"),
                middleResults.stream().filter(TranslationEngine.Result::translated).map(TranslationEngine.Result::chinese).toList());
        assertTrue(middleResults.stream().anyMatch(unit->"original_dialogue_previous_tail".equals(unit.reason())));
        assertEquals(List.of("他说他要去凯那市\n为他的宝贝小皮买东西。"),translated(session,last));
    }

    @Test void gymSignsKeepEachNativeFieldOnItsOwnRow() {
        for(String game:List.of("ruby","sapphire","both")) {
            var session=new TranslationSession(engine);session.configure(game,"");
            assertEquals(List.of("橙华市宝可梦道馆","馆主: 千里"),
                translated(session,"トウカ シティ ポケモンジム\nリーダー センリ"));
            assertEquals(List.of("馆主: 千里","“追求强大力量的男人！”"),
                translated(session,"リーダー センリ\nつよさを おいもとめる おとこ！"));
        }
    }

    @Test void namedAndRepeatedPagesUseTheObservedGameAndValue() {
        var session=new TranslationSession(engine);
        assertEquals(List.of("满充：ABC，谢谢你。"),translated(session,"ミツル『ありがとう ABCさん"));
        assertEquals(List.of("满充：XYZ，谢谢你。"),translated(session,"ミツル『ありがとう XYZさん"));
        assertEquals(List.of("我是久美。","这是我的妹妹留美。"),
                translated(session,"クミ『あたしは クミ！\nこっちは いもうとの ルミ！"));
        assertEquals(List.of("这是我的妹妹留美。","我们一起对战！"),
                translated(session,"こっちは いもうとの ルミ！\nふたりで いっしょに たたかうのよ！"));
    }

    @Test void originalParagraphSplitsDoNotDetermineTheJapanesePageBoundary() {
        var session=new TranslationSession(engine);
        assertEquals(List.of("例如，\n你的木守宫是草属性的。"),
                translated(session,"たとえば あなたの キモリは\nくさタイプ でしょ"));
        assertEquals(List.of("它对水和地面属性优势显著。\n\n但是，它对火属性的\n宝可梦居于劣势。"),
                translated(session,"みずタイプや じめんタイプに つよくて\nほのおタイプが にがて なのよね！"));
    }

    @Test void reusedScrollQuoteExcludesTheOtherRecordsUnseenIntroduction() {
        for(String game:List.of("ruby","sapphire","both")) {
            var session=new TranslationSession(engine);session.configure(game,"");
            String start="はかせは つくえのうえで けんきゅうを\nするよりも じっさいに そとへ とびだして";
            String end="するよりも じっさいに そとへ とびだして\nたいけんする タイプのひと なんです！";
            String expected="博士不是喜欢做案头工作的人。\n他是那种宁愿在外身体力行，\n也不愿在这里阅读的人。";
            assertTrue(translated(session,end).isEmpty());
            assertEquals(List.of(expected),translated(session,start));
            var results=session.translate(List.of(field(end,"recognized"))).regions().getFirst().units();
            assertEquals(List.of(expected),
                results.stream().filter(TranslationEngine.Result::translated).map(TranslationEngine.Result::chinese).toList());
            assertTrue(results.getFirst().sourceQids().size()>1);
        }
    }

    @Test void aScrollWithAnUnseenOrChangedOverlappingLineDoesNotEstablishContinuity() {
        String start="おじさん『なるほど ミツルくんが\nポケモンを つかまえるのを";
        String middle="ポケモンを つかまえるのを\nみまもって くれたのは ABCくん！";
        String end="みまもって くれたのは ABCくん！\nきみ だったんだね";
        var session=new TranslationSession(engine);
        String expected="叔叔：ABC，我想起来了，\n满充收服宝可梦的时候，\n在一旁关照他的就是你吧。";
        assertTrue(translated(session,start).isEmpty());
        assertTrue(translated(session,end).isEmpty());
        session.resetLayout();
        assertEquals(List.of(expected),translated(session,middle));
        translated(session,start);
        translated(session,middle);
        assertTrue(translated(session,end.replace("ABC","XYZ")).isEmpty());
        translated(session,start);
        translated(session,middle);
        assertEquals(List.of(expected),translated(session,end));
    }

    @Test void aSharedOpeningWithDifferentEndingsStillWaitsForTheEnding() {
        var session=new TranslationSession(engine);
        String opening="わしら にんげんや ポケモンに\nいのちが あるように";
        String sea="いのちが あるように\nこの うみだって いきている‥‥";
        String land="いのちが あるように\nこの だいちだって いきている‥‥";
        assertTrue(translated(session,opening).isEmpty());
        assertEquals(List.of("正如人类与宝可梦拥有生命，\n大海也是活着的..."),translated(session,sea));
        session.resetLayout();
        assertTrue(translated(session,opening).isEmpty());
        assertEquals(List.of("正如人类与宝可梦拥有生命，\n大地也是活着的..."),translated(session,land));
    }

    @Test void originalHarborWordingsWithDifferentLineWrapsKeepVersionCitations() {
        String first="えっ？ ふね ですか？";
        String second="もうしわけ ございません げんざい\nれんらくせんは ないんです‥‥";
        for(String game:List.of("ruby","sapphire","both")) {
            var session=new TranslationSession(engine);
            session.configure(game,"");
            assertEquals(List.of("你说什么？\n你是在找船吗？"),translated(session,first));
            var result=session.translate(List.of(field(second,"recognized"))).regions().getFirst().units().getFirst();
            assertTrue(result.translated());
            assertTrue(List.of("很抱歉，客船服务\n目前不可用...","很抱歉，\n客船服务目前不可用...").contains(result.chinese()));
            assertEquals("both".equals(game)?2:1,result.citations().stream().map(c->c.path("game").asText()).distinct().count());
        }
    }

    @Test void sharedGymGreetingKeepsOriginalWordingAndCurrentPlayer() {
        var session=new TranslationSession(engine);
        String greeting="げんき しとぉや！！\nチャンピオンを めざす XYZ！！";
        var result=session.translate(List.of(field(greeting,"recognized"))).regions().getFirst().units().getFirst();
        assertEquals("喂，未来的冠军XYZ，\n最近怎么样？",result.chinese());
        assertEquals("reviewed_equivalent_dialogue_wording",result.reason());
        assertEquals(7,result.sourceQids().size());
        assertTrue(result.citations().stream().allMatch(c->c.path("ambiguityReview").asText().equals("gym-greeting")));
        assertEquals(List.of("茵郁道馆馆主娜琪可是\n飞行属性宝可梦的高手哦。"),
                translated(session,"ヒワマキシティ ジムの リーダー ナギは\nひこうタイプ ポケモンの つかいてだ！"));
    }

    @Test void towerRibbonNeedsTheActualPrecedingScreenToOverrideWholeRecordConflict() {
        var session=new TranslationSession(engine);
        session.configure("ruby","");
        String award="ABCは リボンを もらった！";
        String reason="つよい トレーナー ７にんを\nかちぬいた きねんの リボンを どうぞ！";
        assertTrue(translated(session,award).isEmpty());
        translated(session,reason);
        assertEquals(List.of("ABC获得了奖章！"),translated(session,award));
        translated(session,reason);
        session.translate(List.of());
        assertTrue(translated(session,award).isEmpty());
    }

    @Test void ambiguousNewsIntroUsesTheSharedQuoteButWaitsForEventSpecificText() {
        var session=new TranslationSession(engine);
        assertEquals(List.of("大家好！\n现在是“宝可梦新闻”时间。"),
                translated(session,"こんにちは\n『ポケモン ニュース』の じかんです"));
        assertTrue(translated(session,"おまたせ しました！").isEmpty());
        assertEquals(List.of("凯那市的努力家\n正在凯那市场上大展身手！"),
                translated(session,"カイナシティの がんばりやさんが\nいちばで ものすごく がんばっています！"));
    }

    @Test void coinQuizUsesTheObservedRoundBeforeTranslatingTheCorrectAnswer() {
        String initial="おぬしの パワーが めざめているか\nたしかめると するかの‥‥";
        String firstQuestion="どれ‥‥ わしの みぎてと ひだりて\nどちらに コインが はいっておるか";
        String retry="つぎは みぎてと ひだりて\nどちらに コインが はいっておるか";
        String choose="どちらに コインが はいっておるか\nちょっかんで えらんで みなさい";
        String correct="おお！ せいかい じゃ！";
        for(String game:List.of("ruby","sapphire","both")) {
            var session=new TranslationSession(engine);
            session.configure(game,"");
            translated(session,choose);
            assertTrue(translated(session,correct).isEmpty());
            for(String page:List.of(initial,firstQuestion,choose))translated(session,page);
            assertEquals(List.of("啊！很好，答对了！"),translated(session,correct));
            for(String page:List.of(retry,choose))translated(session,page);
            assertEquals(List.of("啊！很好，又答对了！"),translated(session,correct));
            for(String page:List.of(retry,choose))translated(session,page);
            session.translate(List.of());
            assertTrue(translated(session,correct).isEmpty());
        }
    }
}
