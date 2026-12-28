// Modified for SMS Backup+ Private 1, including selected upstream Android compatibility fixes. See CHANGELOG.md.
package sms.backup.plus.mail;

import android.content.ContentResolver;
import android.database.Cursor;
import android.net.Uri;
import android.provider.ContactsContract.CommonDataKinds.Email;
import android.provider.ContactsContract.PhoneLookup;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import android.text.TextUtils;
import android.util.Log;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

import static sms.backup.plus.App.LOCAL_LOGV;
import static sms.backup.plus.App.TAG;

public class PersonLookup {
    private static final int MAX_PEOPLE_CACHE_SIZE = 500;

    // simple LRU cache
    private final Map<String, PersonRecord> personCache =
            new LinkedHashMap<String, PersonRecord>(MAX_PEOPLE_CACHE_SIZE + 1, .75F, true) {
                @Override
                public boolean removeEldestEntry(Map.Entry<String, PersonRecord> eldest) {
                    return size() > MAX_PEOPLE_CACHE_SIZE;
                }
            };

    private final ContentResolver resolver;

    public PersonLookup(ContentResolver resolver) {
        this.resolver = resolver;
    }

    /**
     * Look up a person
     * @throws SecurityException if the caller does not hold READ_CONTACTS
     */
    public @NonNull PersonRecord lookupPerson(final String address) {
        if (TextUtils.isEmpty(address)) {
            return new PersonRecord(0, null, null, "-1");
        } else if (!personCache.containsKey(address)) {
            final Uri personUri = Uri.withAppendedPath(PhoneLookup.CONTENT_FILTER_URI, Uri.encode(address));

            Cursor c = null;
            try {
                c = resolver.query(personUri, new String[] {
                    PhoneLookup._ID,
                    PhoneLookup.DISPLAY_NAME
                }, null, null, null);
            } catch (IllegalArgumentException | SecurityException e) {
                // https://github.com/jberkel/sms-backup-plus/issues/870
                // Optional contact names. Fall back to the number.
            }

            final PersonRecord record;
            if (c != null && c.moveToFirst()) {
                final long id = c.getLong(0);

                record = new PersonRecord(
                    id,
                    c.getString(1),
                    null,
                    address
                );
            } else {
                if (LOCAL_LOGV) Log.v(TAG, "Looked up unknown address: " + address);
                record = new PersonRecord(0, null, null, address);
            }
            personCache.put(address, record);

            if (c != null) c.close();
        }
        return personCache.get(address);
    }

}
