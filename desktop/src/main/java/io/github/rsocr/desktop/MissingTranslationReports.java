package io.github.rsocr.desktop;

import java.util.*;
import io.github.rsocr.desktop.Presentation.*;

/** Detect untranslated source runs in the published result, including partial translations. */
final class MissingTranslationReports {
    record Scope(String game,int profile,String player) {}
    record MissingPanel(String key,List<Run> runs) {}
    record Request(Scope scope,List<MissingPanel> panels) {}
    private record Key(Scope scope,MissingPanel panel) {}
    // Keep successful and queued cases for this application run, across capture restarts.
    private final Set<Key> reported=new HashSet<>();

    Request claim(Scope scope,List<Panel> panels) {
        var missing=new ArrayList<MissingPanel>();
        for(var panel:panels) {
            if(panel.status().equals("pending"))continue;
            var runs=panel.runs().stream().filter(run->japanese(run.raw())&&visible(run,panel.clip()))
                    .sorted(Comparator.comparingDouble(Run::y).thenComparingDouble(Run::x)).toList();
            if(runs.isEmpty())continue;
            var candidate=new MissingPanel(panel.key(),runs);
            if(reported.add(new Key(scope,candidate)))missing.add(candidate);
        }
        return missing.isEmpty()?null:new Request(scope,List.copyOf(missing));
    }

    void failed(Request request) {
        for(var panel:request.panels())reported.remove(new Key(request.scope(),panel));
    }

    private static boolean japanese(String text) {
        return text.codePoints().anyMatch(cp->switch(Character.UnicodeScript.of(cp)) {
            case HIRAGANA,KATAKANA,HAN -> true;
            default -> false;
        });
    }

    private static boolean visible(Run run,Box clip) {
        return run.width()>0&&run.height()>0&&clip.width()>0&&clip.height()>0
                &&run.x()<clip.x()+clip.width()&&run.x()+run.width()>clip.x()
                &&run.y()<clip.y()+clip.height()&&run.y()+run.height()>clip.y();
    }
}
