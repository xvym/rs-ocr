package io.github.rsocr.desktop.translation;

import java.awt.image.BufferedImage;
import java.util.List;

/** Identifies static room furniture independently of characters and dialogue ink. */
enum DialogueScene {
    NONE, PETALBURG_HOUSE_1;

    private record Pixel(int x,int y,int rgb) {}
    private static final double[] CAPTURE_GAINS={.984,.82};

    // Offsets from the upper-left corner of the room. The wall window,
    // cabinet and drawers, and paired plants must agree at the same offset.
    private static final List<Pixel> WINDOW=List.of(
        new Pixel(80,9,0x414969),new Pixel(81,11,0xDBD351),new Pixel(83,11,0xB2B2A2),
        new Pixel(85,13,0x414969),new Pixel(92,13,0x619A8A),new Pixel(83,15,0x79B2BA),
        new Pixel(90,15,0xAADBE3),new Pixel(87,21,0x414969),new Pixel(94,21,0xD3D3B2));
    private static final List<Pixel> CABINETS=List.of(
        new Pixel(20,15,0xFBF382),new Pixel(4,23,0xFBFBFB),new Pixel(12,25,0xBABAF3),
        new Pixel(27,28,0xE3DBF3),new Pixel(5,31,0xCB6930),new Pixel(35,13,0xD3CB61),
        new Pixel(49,17,0xBAAA51),new Pixel(40,23,0x414969),new Pixel(54,35,0xAA8A38));
    private static final List<Pixel> PLANTS=List.of(
        new Pixel(132,22,0xC3FBAA),new Pixel(135,22,0xA2CB69),new Pixel(138,21,0x82AA49),
        new Pixel(147,24,0x82AA49),new Pixel(151,22,0xA2CB69),new Pixel(156,25,0xC3FBAA),
        new Pixel(132,37,0x414969),new Pixel(155,37,0x414969),new Pixel(159,45,0x9A9210));

    static DialogueScene identify(BufferedImage image) {
        if(image==null||image.getWidth()!=240||image.getHeight()!=160)return NONE;
        int matches=0;
        for(int y=-24;y<91;y++)for(int x=-40;x<105;x++) {
            for(double gain:CAPTURE_GAINS) {
                if(!agrees(image,x,y,gain,WINDOW,6)||!agrees(image,x,y,gain,CABINETS,5)||!agrees(image,x,y,gain,PLANTS,5))continue;
                if(++matches>1)return NONE;
                break;
            }
        }
        return matches==1?PETALBURG_HOUSE_1:NONE;
    }

    private static boolean agrees(BufferedImage image,int x,int y,double gain,List<Pixel> furniture,int minimum) {
        int differences=0,visible=0;
        for(var pixel:furniture) {
            int px=x+pixel.x(),py=y+pixel.y();
            if(px<0||px>=240||py<0||py>=104)continue;
            visible++;
            int color=image.getRGB(px,py);
            if(!near(color,pixel.rgb(),16,gain)||!near(color,pixel.rgb(),8,gain)||!near(color,pixel.rgb(),0,gain))
                if(++differences>1)return false;
        }
        return visible>=minimum;
    }

    private static boolean near(int observed,int reference,int channel,double gain) {
        return Math.abs(((observed>>channel)&255)-((reference>>channel)&255)*gain)<=16;
    }
}
