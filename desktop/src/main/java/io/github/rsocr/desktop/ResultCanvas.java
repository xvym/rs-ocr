package io.github.rsocr.desktop;

import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.image.*;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.TextAlignment;
import javafx.scene.text.Text;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/** Both boards share exactly the same 240x160 letterboxed transform. */
public final class ResultCanvas extends Region {
    static final double DIALOGUE_FONT_SIZE=10.5;
    private static final double LINE_HEIGHT=1.18;
    private static final double DIALOGUE_MARGIN=4;
    private static final Set<String> DIALOGUE_PANELS=Set.of("field_dialog","intro_dialog","boot_dialog",
            "battle_message","battle_prompt","blender_message","party_recovery");
    private static final String CHINESE_CHARACTER="[\\p{IsHan}，。！？、：；…（）《》「」“”]";
    private static final Pattern CHINESE_LINE_WRAP=Pattern.compile("(?<="+CHINESE_CHARACTER+")\n(?="+CHINESE_CHARACTER+")");
    private final Canvas canvas=new Canvas();
    private final boolean source;
    private List<Presentation.Panel> panels=List.of();
    private Image image;
    private String message="";
    public ResultCanvas(boolean source) { this.source=source;getChildren().add(canvas);setMinSize(0,0);setPrefSize(720,480); }
    public void show(Image image,List<Presentation.Panel> panels,String message) {
        if(this.image==image && this.panels.equals(panels) && Objects.equals(this.message,message))return;
        this.image=image;this.panels=List.copyOf(panels);this.message=message;draw();
    }
    public List<Presentation.Panel> panels() { return panels; }
    public Presentation.Fit fit() { return Presentation.Fit.inside(getWidth(),getHeight()); }
    @Override protected void layoutChildren() {
        if(canvas.getWidth()==getWidth() && canvas.getHeight()==getHeight())return;
        canvas.setWidth(getWidth());canvas.setHeight(getHeight());draw();
    }
    private void draw() {
        var g=canvas.getGraphicsContext2D();g.setTransform(1,0,0,1,0,0);
        g.setFill(Color.web("#e5ebf3"));g.fillRect(0,0,canvas.getWidth(),canvas.getHeight());
        var fit=fit();if(fit.scale()<=0)return;
        g.translate(fit.x(),fit.y());g.scale(fit.scale(),fit.scale());
        g.setFill(source?Color.web("#111d30"):Color.web("#fafcff"));g.fillRect(0,0,240,160);
        if(source && image!=null) { g.setImageSmoothing(false);g.drawImage(image,0,0,240,160); }
        if(!source)for(var panel:panels)drawPanel(g,panel);
        if((source?image==null:panels.isEmpty()) && !message.isBlank()) {
            g.setFill(source?Color.web("#ccd9ec"):Color.web("#64758d"));g.setFont(Font.font("Microsoft YaHei",5.3));g.setTextAlign(TextAlignment.CENTER);
            g.fillText(message,120,82,210);g.setTextAlign(TextAlignment.LEFT);
        }
    }
    private void drawPanel(GraphicsContext g,Presentation.Panel panel) {
        if(panel.frame()!=null) {
            var b=panel.frame();g.setFill(Color.web("#eef3fc"));g.fillRoundRect(b.x()+.4,b.y()+.4,b.width()-.8,b.height()-.8,2,2);
            g.setStroke(Color.web("#9bacc6"));g.setLineWidth(.55);g.strokeRoundRect(b.x()+.4,b.y()+.4,b.width()-.8,b.height()-.8,2,2);
        }
        for(var selection:panel.selections()) {
            g.setFill(Color.web("#dbe8ff"));g.fillRect(selection.x(),selection.y(),selection.width(),selection.height());
            g.setStroke(Color.web("#3469c6"));g.setLineWidth(.65);g.strokeRect(selection.x(),selection.y(),selection.width(),selection.height());
        }
        g.save();var clip=panel.clip();g.beginPath();g.rect(clip.x(),clip.y(),clip.width(),clip.height());g.clip();
        // Every glyph/label stays at its observed position; gaps preserve columns and values.
        for(var run:panel.runs()) {
            g.save();g.beginPath();g.rect(run.x(),run.y(),run.width(),run.height());g.clip();
            g.setFill(run.unknown()?Color.web("#b42337"):Color.web("#152f52"));
            double size=run.height()>=16?12:Math.min(10,run.height()+.2);
            g.setFont(Font.font("Microsoft YaHei",size));
            g.fillText(run.raw(),run.x(),run.y()+(run.height()>=16?12:run.height()-.6),run.width());g.restore();
        }
        for(var translation:translationLayout(panel))drawTranslation(g,translation);
        for(var pointer:panel.pointers()) {
            g.setFill(Color.web("#3469c6"));g.fillPolygon(new double[]{pointer.x()+1,pointer.x()+6,pointer.x()+1},new double[]{pointer.y()+3,pointer.y()+8,pointer.y()+13},3);
        }
        if(panel.status().equals("pending")) {g.setFill(Color.web("#64758d"));g.setFont(Font.font("Microsoft YaHei",6));g.fillText("等待文字稳定…",clip.x()+3,clip.y()+10,Math.max(1,clip.width()-6));}
        g.restore();
    }
    public record TextLayout(double fontSize,List<String> lines) {}
    record PlacedTranslation(Presentation.Box box,TextLayout text) {}

    static List<PlacedTranslation> translationLayout(Presentation.Panel panel) {
        var blocks=panel.translations();
        if(blocks.isEmpty())return List.of();
        boolean dialogue=DIALOGUE_PANELS.contains(panel.key());
        if(dialogue&&panel.frame()!=null&&panel.runs().isEmpty()&&panel.pointers().isEmpty()&&panel.selections().isEmpty()) {
            // The visible dialogue owns this whole frame. Reflow its published
            // units together while keeping the individual source spans intact.
            var ordered=blocks.stream().sorted(Comparator.comparingDouble((Presentation.TextBlock block)->block.box().y())
                    .thenComparingDouble(block->block.box().x())).toList();
            String text=String.join("\n",ordered.stream().map(Presentation.TextBlock::text).toList());
            var clip=panel.clip();var frame=panel.frame();
            double left=Math.max(Math.max(clip.x(),frame.x())+DIALOGUE_MARGIN,
                    ordered.stream().mapToDouble(block->block.box().x()).min().orElseThrow());
            double top=Math.max(clip.y(),frame.y())+DIALOGUE_MARGIN;
            double right=Math.min(clip.x()+clip.width(),frame.x()+frame.width())-DIALOGUE_MARGIN;
            double bottom=Math.min(clip.y()+clip.height(),frame.y()+frame.height())-DIALOGUE_MARGIN;
            if(right>left&&bottom>top) {
                var box=new Presentation.Box(left,top,right-left,bottom-top);
                return List.of(new PlacedTranslation(box,textLayout(reflowChinese(text),box.width(),box.height(),DIALOGUE_FONT_SIZE)));
            }
        }
        double preferredSize=dialogue?DIALOGUE_FONT_SIZE:12;
        return blocks.stream().map(block->{
            var box=block.box();
            String text=dialogue?reflowChinese(block.text()):block.text();
            return new PlacedTranslation(box,textLayout(text,box.width(),box.height(),preferredSize));
        }).toList();
    }

    private static String reflowChinese(String text) {
        return CHINESE_LINE_WRAP.matcher(text).replaceAll("");
    }

    public static TextLayout textLayout(String text,double width,double height) {
        return textLayout(text,width,height,12);
    }

    private static TextLayout textLayout(String text,double width,double height,double preferredSize) {
        var probe=new Text();
        // Keep a line break between paragraphs without spending a row on the
        // original page separator in the fixed-height result panel.
        var paragraphs=text.lines().filter(line->!line.isBlank()).toList();
        for(double size=preferredSize;size>=2;size-=.25) {
            var lines=new ArrayList<String>();
            probe.setFont(Font.font("Microsoft YaHei",size));
            for(String paragraph:paragraphs) {
                var line=new StringBuilder();
                for(int at=0;at<paragraph.length();) {
                    int cp=paragraph.codePointAt(at);String next=new String(Character.toChars(cp));at+=Character.charCount(cp);
                    probe.setText(line+next);
                    if(!line.isEmpty()&&probe.getLayoutBounds().getWidth()>width) {
                        lines.add(line.toString());
                        line.setLength(0);
                    }
                    line.append(next);
                }
                lines.add(line.toString());
            }
            if(lines.size()*size*LINE_HEIGHT<=height)return new TextLayout(size,List.copyOf(lines));
        }
        throw new IllegalArgumentException("译文无法放入当前文字区域");
    }
    private void drawTranslation(GraphicsContext g,PlacedTranslation translation) {
        var b=translation.box();var layout=translation.text();g.save();g.beginPath();g.rect(b.x(),b.y(),b.width(),b.height());g.clip();
        g.setFill(Color.web("#152f52"));g.setFont(Font.font("Microsoft YaHei",layout.fontSize()));int row=0;
        for(String line:layout.lines())g.fillText(line,b.x(),b.y()+layout.fontSize()*(1+row++*LINE_HEIGHT));g.restore();
    }
    public static WritableImage image(java.awt.image.BufferedImage source) {
        if(source==null)return null;
        var result=new WritableImage(source.getWidth(),source.getHeight());
        int[] pixels=source.getRGB(0,0,source.getWidth(),source.getHeight(),null,0,source.getWidth());
        result.getPixelWriter().setPixels(0,0,source.getWidth(),source.getHeight(),PixelFormat.getIntArgbInstance(),pixels,0,source.getWidth());return result;
    }
}
