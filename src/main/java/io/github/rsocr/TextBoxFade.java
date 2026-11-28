package io.github.rsocr;

import com.fasterxml.jackson.databind.JsonNode;
import java.awt.image.BufferedImage;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.stream.StreamSupport;

/** Recovers native dialogue boxes whose border still proves a uniform GBA palette fade. */
public final class TextBoxFade {
    private record Run(int y,int left,int right,int index) {}
    private record Window(List<Run> runs,int[][] palette,int[] bounds,Run border,int channelShift) {}
    private final List<Window> windows;

    public TextBoxFade(JsonNode profiles) {
        windows=StreamSupport.stream(profiles.spliterator(),false)
            .filter(p->List.of("battle_message","field_dialog").contains(p.path("key").asText()))
            .flatMap(p->StreamSupport.stream(p.path("variants").spliterator(),false))
            .filter(v->List.of("battle_red","dialogue_jp").contains(v.path("id").asText()))
            .map(TextBoxFade::window).toList();
    }

    private static Window window(JsonNode variant) {
        var palette=new int[16][];
        for(var entry:variant.path("palette"))
            palette[entry.path("index").asInt()]=values(entry.path("rgb5"));
        var runs=StreamSupport.stream(variant.path("fixed_runs").spliterator(),false)
            .map(run->new Run(run.get(0).asInt(),run.get(1).asInt(),run.get(2).asInt(),run.get(3).asInt())).toList();
        var border=runs.stream().filter(r->palette[r.index][strongestChannel(palette[r.index])]>=24)
            .max(Comparator.comparingInt(r->r.right-r.left)).orElseThrow();
        return new Window(runs,palette,values(variant.path("detection_roi")),border,16-8*strongestChannel(palette[border.index]));
    }
    private static int[] values(JsonNode array) {
        return StreamSupport.stream(array.spliterator(),false).mapToInt(JsonNode::asInt).toArray();
    }
    private static int strongestChannel(int[] rgb) {
        int channel=0;
        for(int i=1;i<rgb.length;i++)if(rgb[i]>rgb[channel])channel=i;
        return channel;
    }

    public BufferedImage recover(BufferedImage image,double gain) {
        if(!(gain>0))return image;
        for(var window:windows) {
            var recovered=recover(window,image,gain);
            if(recovered!=image)return recovered;
        }
        return image;
    }
    private static BufferedImage recover(Window window,BufferedImage image,double gain) {
        var border=window.border;
        var palette=window.palette;
        var runs=window.runs;
        int rgb=image.getRGB((border.left+border.right)/2,border.y);
        int step=palette[border.index][(16-window.channelShift)/8]-(int)Math.round(((rgb>>window.channelShift)&255)*31/(255*gain));
        // Require multiple distinct surviving border colors. A black or nearly
        // black frame cannot provide layout or character evidence.
        if(step<2||step>15)return image;
        int anchor=color(palette[border.index],step,gain);
        for(int x:new int[]{border.left+8,(border.left+border.right)/2,border.right-9})
            if(distance(image.getRGB(x,border.y),anchor)>6)return image;
        int[] faded=new int[palette.length],normal=new int[palette.length],seen=new int[palette.length],matched=new int[palette.length];
        for(int i=0;i<palette.length;i++)if(palette[i]!=null) {
            faded[i]=color(palette[i],step,gain);
            normal[i]=color(palette[i],0,gain);
        }
        for(var run:runs)for(int x=run.left;x<run.right;x++) {
            seen[run.index]++;
            if(distance(image.getRGB(x,run.y),faded[run.index])<=6)matched[run.index]++;
        }
        var confirmedColors=new HashSet<Integer>();
        for(int i=0;i<seen.length;i++)if(seen[i]>=200) {
            if(matched[i]*100<seen[i]*96)return image;
            if(faded[i]!=0)confirmedColors.add(faded[i]);
        }
        if(confirmedColors.size()<2)return image;

        var recovered=new BufferedImage(image.getWidth(),image.getHeight(),BufferedImage.TYPE_INT_RGB);
        var pixels=image.getRGB(0,0,image.getWidth(),image.getHeight(),null,0,image.getWidth());
        int offset=(int)Math.round(step*255*gain/31);
        int[] box=window.bounds;
        for(int y=box[1];y<box[1]+box[3];y++)for(int x=box[0];x<box[0]+box[2];x++) {
            int i=y*image.getWidth()+x;
            int current=pixels[i];
            pixels[i]=(restore((current>>16)&255,offset)<<16)|
                (restore((current>>8)&255,offset)<<8)|restore(current&255,offset);
        }
        for(var run:runs)for(int x=run.left;x<run.right;x++) {
            if(distance(image.getRGB(x,run.y),faded[run.index])<=6)
                pixels[run.y*image.getWidth()+x]=normal[run.index];
        }
        recovered.setRGB(0,0,image.getWidth(),image.getHeight(),pixels,0,image.getWidth());
        return recovered;
    }

    private static int restore(int channel,int offset) {
        // Clipped channels no longer contain a recoverable value. Leaving them
        // low preserves the red wait arrow and avoids turning clipping into ink.
        return channel==0?0:Math.min(255,channel+offset);
    }

    private static int color(int[] rgb5,int step,double gain) {
        int rgb=0;
        for(int value:rgb5) {
            int channel=Math.max(0,value-step);
            rgb=(rgb<<8)|(int)Math.round(((channel<<3)|(channel>>2))*gain);
        }
        return rgb;
    }

    private static int distance(int a,int b) {
        return Math.max(Math.abs(((a>>16)&255)-((b>>16)&255)),
            Math.max(Math.abs(((a>>8)&255)-((b>>8)&255)),Math.abs((a&255)-(b&255))));
    }
}
