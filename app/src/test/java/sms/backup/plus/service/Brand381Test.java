// Private 3.8.1 • rendered Android assets. Apache-2.0.
package sms.backup.plus.service;
import android.app.Application;
import android.graphics.*;
import android.graphics.drawable.*;
import android.content.res.Configuration;
import android.view.*;
import java.io.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import sms.backup.plus.R;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,qualifiers="w393dp-h852dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class Brand381Test {
    final Application app=RuntimeEnvironment.getApplication();
    static Bitmap draw(Drawable item,int size) {
        Bitmap b=Bitmap.createBitmap(size,size,Bitmap.Config.ARGB_8888);
        item.setBounds(0,0,size,size);item.draw(new Canvas(b));return b;
    }
    static void save(Bitmap b,String name)throws IOException{
        File dir=new File("build/diagnostic-checks");dir.mkdirs();
        try(FileOutputStream f=new FileOutputStream(new File(dir,name+".png"))){
            assertTrue(b.compress(Bitmap.CompressFormat.PNG,100,f));
        }
    }
    @Test public void launcherContainsTwoIndependentFormsAndTintableNegativeSpace()throws Exception{
        Drawable launcher=app.getDrawable(R.drawable.ic_sms_backup);
        assertTrue(launcher instanceof AdaptiveIconDrawable);
        AdaptiveIconDrawable adaptive=(AdaptiveIconDrawable)launcher;
        assertNotNull(adaptive.getMonochrome());
        Bitmap colour=draw(adaptive.getForeground(),1080);
        Bitmap mono=draw(adaptive.getMonochrome(),1080);
        for(Bitmap b:new Bitmap[]{colour,mono}){
            assertEquals(0,Color.alpha(b.getPixel(540,427)));
            assertEquals(255,Color.alpha(b.getPixel(540,340)));
            assertEquals(0,Color.alpha(b.getPixel(540,650)));
            assertEquals(255,Color.alpha(b.getPixel(540,738)));
            assertEquals(0,Color.alpha(b.getPixel(540,609)));
            for(int y=0;y<1080;y++)for(int x=0;x<1080;x++)
                if(Color.alpha(b.getPixel(x,y))>40)assertTrue((x-540)*(x-540)+(y-540)*(y-540)<=330*330);
        }
        assertEquals(0xff08ebc8,colour.getPixel(540,730));
        assertEquals(Color.WHITE,mono.getPixel(540,730));
        save(draw(launcher,432),"launcher");
        save(mono,"themed-mask");
    }
    @Test public void statusSilhouetteKeepsWhitespaceAtNotificationSize()throws Exception{
        Bitmap b=draw(app.getDrawable(R.drawable.ic_private_status),24);
        assertEquals(0,Color.alpha(b.getPixel(12,7)));
        assertTrue(Color.alpha(b.getPixel(12,4))>235);
        assertTrue(Color.alpha(b.getPixel(12,20))>235);
        assertEquals(0,Color.alpha(b.getPixel(12,14)));
        assertEquals(0,Color.alpha(b.getPixel(0,0)));
        save(b,"status-icon");
    }
    @Test public void lightAndDarkHeadersUseTheSameGeometry()throws Exception{
        Configuration c=new Configuration(app.getResources().getConfiguration());
        c.uiMode=(c.uiMode&~Configuration.UI_MODE_NIGHT_MASK)|Configuration.UI_MODE_NIGHT_YES;
        Bitmap day=draw(app.getDrawable(R.drawable.ic_archive_header),108);
        Bitmap night=draw(app.createConfigurationContext(c).getDrawable(R.drawable.ic_archive_header),108);
        assertEquals(0xff0e2349,day.getPixel(54,16));assertEquals(0xfff3f7ff,night.getPixel(54,16));
        for(int y=0;y<108;y++)for(int x=0;x<108;x++)
            assertEquals(Color.alpha(day.getPixel(x,y)),Color.alpha(night.getPixel(x,y)));
        save(draw(app.getDrawable(R.drawable.ic_archive_badge),512),"badge");
    }
}
