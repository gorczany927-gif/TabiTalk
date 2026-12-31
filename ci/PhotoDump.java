import nie.translator.rtranslator.tabitalk.*;
import nie.translator.rtranslator.tabitalk.ocr.*;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.*; import java.nio.file.*; import java.util.*;
/** models assets imgDir outDir : one <photo>.lines per photograph (as photo mode reads it) */
public class PhotoDump {
  public static void main(String[] a) throws Exception {
    String m=a[0]+"/", as=a[1]+"/"; new File(a[3]).mkdirs();
    try (OcrEngine e=new OcrEngine(m+"det.onnx",m+"rec.onnx",new FileInputStream(as+"ocr/ppocrv5_dict.txt"),4)) {
      e.maxSideLen=2400;
      e.setSecondRecognizer(m+"rec2.onnx",new FileInputStream(as+"ocr/ppocrv6_small_dict.txt"),4);
      e.setParseq(new ParseqRecognizer(m+"ndl30.onnx",m+"ndl50.onnx",new FileInputStream(as+"ocr/ndlmoji_charset.txt"),4));
      e.parseqOnAllLines=true;
      File[] fs=new File(a[2]).listFiles((d,n)->n.endsWith(".jpg")); Arrays.sort(fs);
      for (File f: fs) {
        Path o=Paths.get(a[3],f.getName().replace(".jpg",".lines")); if (Files.exists(o)&&!Boolean.getBoolean("force")) continue;
        BufferedImage b=ImageIO.read(f); int s=Math.max(b.getWidth(),b.getHeight());
        if (s>2400){double r=2400.0/s;int w=(int)(b.getWidth()*r),h=(int)(b.getHeight()*r);BufferedImage t=new BufferedImage(w,h,BufferedImage.TYPE_INT_RGB);t.createGraphics().drawImage(b.getScaledInstance(w,h,java.awt.Image.SCALE_AREA_AVERAGING),0,0,null);b=t;}
        long t0=System.currentTimeMillis();
        List<OcrEngine.Line> ls=e.runPhoto(new RgbImage(b.getWidth(),b.getHeight(),b.getRGB(0,0,b.getWidth(),b.getHeight(),null,0,b.getWidth())),null);
        StringBuilder sb=new StringBuilder(b.getWidth()+"\t"+b.getHeight()+"\n");
        for (OcrEngine.Line l: ls){ sb.append(l.confidence).append('\t').append(l.vertical); for(int i=0;i<4;i++) sb.append('\t').append(l.box.x[i]).append('\t').append(l.box.y[i]); sb.append('\t').append(l.text.replace('\n',' ')).append('\n'); }
        Files.write(o,sb.toString().getBytes("UTF-8")); System.out.println(f.getName()+" "+ls.size()+" "+(System.currentTimeMillis()-t0)+" ms");
      }
    }
  }
}
