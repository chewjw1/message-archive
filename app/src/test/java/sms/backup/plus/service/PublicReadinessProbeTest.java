package sms.backup.plus.service;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import sms.backup.plus.App;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35, application=PublicReadinessProbeTest.TestApplication.class)
public class PublicReadinessProbeTest {
  public static class TestApplication extends App {
    public void onCreate() {
      try {
        for(String name:new String[]{"append.tmp","archive-part-0.tmp","archive-part-1.tmp","archive-part-2.tmp","archive-part-3.tmp","unrelated.tmp"})
          Files.write(new File(getCacheDir(),name).toPath(),new byte[]{1,2,3});
      }catch(IOException e){throw new IllegalStateException(e);}
      super.onCreate();
    }
  }
  @Test public void legacyTemporaryFileIsCleanedAtStartup(){
    File dir=RuntimeEnvironment.getApplication().getCacheDir();
    assertTrue(new File(dir,"unrelated.tmp").isFile());
    assertFalse(new File(dir,"append.tmp").exists());
  }
  @Test public void parallelTemporaryFilesAreCleanedAtStartup(){
    File dir=RuntimeEnvironment.getApplication().getCacheDir();
    int left=0; for(int i=0;i<4;i++) if(new File(dir,"archive-part-"+i+".tmp").exists()) left++;
    assertEquals("staging files left after app startup",0,left);
  }
}
