package io.github.rsocr.desktop;

import io.github.rsocr.OcrEngine.Region;
import java.awt.image.BufferedImage;
import java.util.*;

/** A native battle cursor occupies a reserved menu cell, separate from the move/action text. */
public final class BattleCursor {
    private final CursorPixels pixels;
    public BattleCursor(CursorPixels pixels) {this.pixels=pixels;}
    public BufferedImage textImage(BufferedImage source,List<Region> regions) {
        var cells=new ArrayList<int[]>();
        for(var region:regions) {
            String type=region.typeCandidates().getFirst();
            for(int y:new int[]{120,136})for(int x:new int[]{8,72,144,192})
                if(pixels.battleArrow(source,type,x,y))cells.add(new int[]{x,y});
        }
        if(cells.isEmpty())return source;
        var text=new BufferedImage(240,160,BufferedImage.TYPE_INT_RGB);
        text.setRGB(0,0,240,160,source.getRGB(0,0,240,160,null,0,240),0,240);
        for(var cell:cells) {
            // The verified cursor's top-left pixel is background, outside its native foreground mask.
            int background=source.getRGB(cell[0],cell[1]);
            for(int y=0;y<16;y++)for(int x=0;x<8;x++)text.setRGB(cell[0]+x,cell[1]+y,background);
        }
        return text;
    }
    public static boolean isBattleMenu(String type) {
        return type.equals("battle_moves")||type.equals("battle_action");
    }
    public static boolean isCell(String type,int x,int y) {
        return (y==120||y==136) && switch(type) {
            case "battle_moves" -> x==8||x==72;
            case "battle_action" -> x==144||x==192;
            default -> false;
        };
    }
}
