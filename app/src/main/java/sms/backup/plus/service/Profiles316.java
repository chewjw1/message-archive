// Private 3.16. Apache-2.0.
package sms.backup.plus.service;
import android.content.*;

/** An absent mask used to select Balanced. Never reinterpret it on an upgrade. */
final class Profiles316 {
    static synchronized void initialize(Context app){
        SharedPreferences rules=MessageFilter.settings(app);
        if(!rules.getAll().isEmpty()||!Vault.prefs(app).getAll().isEmpty())return;
        for(String name:app.databaseList())if(name.startsWith("archive-")||name.startsWith("coverage39-"))return;
        rules.edit().putInt("mask",0).putInt("maskVersion",MessageFilter.VERSION).apply();
    }
    static String label(int mask){
        if(mask==0)return "Complete";
        if(mask==FilterRules.DEFAULT)return "Balanced";
        return "Custom";
    }
    static String description(Context c){
        SharedPreferences rules=MessageFilter.settings(c);
        String preset=label(MessageFilter.mask(rules));
        if(!rules.getString("blocked","").isEmpty()||!rules.getString("phrases","").isEmpty()
                ||!rules.getString("trusted","").isEmpty()||!MessageFilter.exceptions(c).isEmpty())return "Custom";
        return preset;
    }
}
