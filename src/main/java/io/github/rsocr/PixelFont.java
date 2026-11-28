package io.github.rsocr;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.*;

/** Raw bitmap candidates. No corpus matching or linguistic disambiguation. */
public final class PixelFont {
    public record Glyph(int font, int code, String text, int[] rows) {}
    public record Match(List<String> candidates, int distance, int runnerUpDistance) {}
    private final List<Glyph> glyphs;

    public PixelFont(ObjectMapper mapper) throws IOException {
        var all=new ArrayList<Glyph>();
        for(String resource:List.of("/ocr/fonts.json","/ocr/expanded-fonts.json")) {
            try(var in=PixelFont.class.getResourceAsStream(resource)) {
                all.addAll(List.of(mapper.treeToValue(mapper.readTree(in).get("glyphs"),Glyph[].class)));
            }
        }
        glyphs=List.copyOf(all);
    }

    public Match match(int font, int[] rows, int width) {
        int best=129,second=129;
        var candidates=new ArrayList<String>();
        int mask=(255 << (8-width)) & 255;
        for(var g:glyphs) if(g.font()==font) {
            int distance=distance(g,rows,mask);
            if(distance<best) { second=best;best=distance;candidates.clear();candidates.add(g.text()); }
            else if(distance==best) { if(!candidates.contains(g.text())) candidates.add(g.text()); }
            else second=Math.min(second,distance);
        }
        return new Match(List.copyOf(candidates),best,second);
    }

    int distanceTo(int font,int[] rows,int width,String text) {
        int mask=(255 << (8-width)) & 255,best=129;
        for(var glyph:glyphs)if(glyph.font()==font&&glyph.text().equals(text))
            best=Math.min(best,distance(glyph,rows,mask));
        return best;
    }

    private static int distance(Glyph glyph,int[] rows,int mask) {
        int distance=0;
        for(int y=0;y<16;y++)distance+=Integer.bitCount((rows[y]^glyph.rows()[y]) & mask);
        return distance;
    }
}
