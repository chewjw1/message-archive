// Synthetic upgrade and filter safety checks. Apache-2.0.
package sms.backup.plus.service;
import android.app.Application;
import android.content.SharedPreferences;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import static sms.backup.plus.service.ArchiveSafetyTest.EMAIL;
@RunWith(RobolectricTestRunner.class) @Config(sdk=35)
public class Profiles316Test {
    Application app;
    SharedPreferences p,s;
    @Before public void init(){
        app=RuntimeEnvironment.getApplication();
        p=Vault.prefs(app);s=MessageFilter.settings(app);
        s.edit().clear().commit();p.edit().clear().commit();
    }
    @Test public void freshInstallHasNoExclusionsAndNoExtraPermissions(){
        Profiles316.initialize(app);
        assertEquals("Complete",Profiles316.description(app));
        assertEquals(0,MessageFilter.mask(s));
        assertEquals("filters35/initial",MessageFilter.revision(app));
        assertTrue(p.getAll().isEmpty());
    }
    @Test public void legacyUnspecifiedFiltersRemainBalancedAfterResume()throws Exception{
        Browser310Test f=new Browser310Test();f.setup();
        try{
            f.seed();s.edit().clear().commit();
            String scope=Backfill.scope(app);
            Profiles316.initialize(app);Privacy315.migrateOptions(app);
            assertFalse(s.contains("mask"));assertEquals(14,Integer.bitCount(MessageFilter.mask(s)));
            assertEquals("Balanced",Profiles316.description(app));
            assertFalse(MessageFilter.save(app,s.edit().putInt("mask",0)));
            assertEquals(scope,Backfill.scope(app));f.intact();
        }finally{f.after();}
    }
    @Test public void disconnectedOlderDatabaseKeepsItsImplicitMask(){
        try(Index i=new Index(app,EMAIL)){i.db();}
        Profiles316.initialize(app);
        assertFalse(s.contains("mask"));assertEquals(FilterRules.DEFAULT,MessageFilter.mask(s));
    }
    @Test public void changingPresetIsOnlyADraftAndLeavesLocalRulesAlone(){
        s.edit().putString("trusted","2025550123").putInt("mask",3).putInt("maskVersion",35).putString("rev","saved").commit();
        Profiles316.initialize(app);Privacy315.migrateOptions(app);
        try(var screen=Robolectric.buildActivity(FilterActivity.class).setup()){
            screen.get().selectPreset(0);
            screen.get().selectPreset(FilterRules.DEFAULT);
            assertEquals("Custom",Profiles316.description(app));
            assertEquals(3,MessageFilter.mask(s));assertEquals("filters35/saved",MessageFilter.revision(app));
            assertEquals("2025550123",Privacy315.option(app,s,"trusted"));
        }
    }
    @Test public void cannotSilentlyIgnoreBrokenProtectedRules(){
        s.edit().putString("blocked","damaged").putBoolean("protected.blocked",true).commit();
        assertThrows(IllegalStateException.class,()->new MessageFilter(app));
        assertEquals("damaged",s.getString("blocked",""));
    }
}
