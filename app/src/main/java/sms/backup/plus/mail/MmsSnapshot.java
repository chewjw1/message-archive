// SMS Backup+ Private 3.8. Apache-2.0.
package sms.backup.plus.mail;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.database.Cursor;
import android.net.Uri;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import sms.backup.plus.Consts;

/**
 * One immutable view of an MMS for a single pass through the phone. Binary data
 * remains in the provider until serialization. Never cache across approvals.
 */
public final class MmsSnapshot {
    public static final class Recipient {
        public final String address, role;
        private Recipient(String address, String role) { this.address=address; this.role=role; }
    }
    public static final class Part {
        public final String id, type, filename, text, sequence;
        private Part(String id,String type,String filename,String text,String sequence) {
            this.id=id; this.type=type; this.filename=filename; this.text=text; this.sequence=sequence;
        }
        public boolean layout() { return "application/smil".equalsIgnoreCase(type); }
        public boolean inlineText() { return type.regionMatches(true,0,"text/",0,5) && !text.isEmpty(); }
    }
    public final long id;
    public final List<Recipient> recipients;
    public final List<Part> parts;
    public final String subject;

    public MmsSnapshot(ContentResolver resolver,long id,String subject) {
        this.id=id; this.subject=subject;
        Uri uri=ContentUris.withAppendedId(Consts.MMS_PROVIDER,id);
        recipients=readRecipients(resolver, Uri.withAppendedPath(uri,"addr"));
        parts=readParts(resolver, Uri.withAppendedPath(uri,"part"));
    }

    private static String string(Cursor row, int index) {
        return index<0 || row.isNull(index) ? "" : row.getString(index);
    }
    private static String field(Cursor row, int index) {
        String value=string(row,index);
        if(value.indexOf('\r')>=0 || value.indexOf('\n')>=0 || value.indexOf('\0')>=0)
            throw new IllegalArgumentException("Invalid MMS field");
        return value;
    }

    static List<Recipient> readRecipients(ContentResolver resolver, Uri uri) {
        List<Recipient> recipients=new ArrayList<>();
        try(Cursor c=resolver.query(uri,null,null,null,null)) {
            if(c==null) throw new IllegalStateException("Missing MMS address list");
            int address=c.getColumnIndexOrThrow("address"), role=c.getColumnIndexOrThrow("type");
            while(c.moveToNext()) {
                recipients.add(new Recipient(field(c,address),field(c,role)));
            }
        }
        return Collections.unmodifiableList(recipients);
    }

    static List<Part> readParts(ContentResolver resolver, Uri uri) {
        List<Part> parts=new ArrayList<>();
        // Keep the 3.x serialization order so its existing MIME hash remains
        // valid. Store seq separately to reconstruct the source ordering.
        try(Cursor c=resolver.query(uri,null,null,null,null)) {
            if(c==null) throw new IllegalStateException("Missing MMS parts");
            int ct=c.getColumnIndexOrThrow("ct"), id=c.getColumnIndex("_id"),
                name=c.getColumnIndex("cl"), text=c.getColumnIndex("text"), seq=c.getColumnIndex("seq");
            while(c.moveToNext()) {
                String type=field(c,ct);
                if(type.isEmpty()) throw new IllegalArgumentException("Missing MMS type");
                Part part=new Part(string(c,id),type,string(c,name),string(c,text),string(c,seq));
                if(!part.inlineText() && !part.layout() && (part.id.isEmpty() || Long.parseLong(part.id)<=0))
                    throw new IllegalArgumentException("Missing MMS media ID");
                parts.add(part);
            }
        }
        return Collections.unmodifiableList(parts);
    }
}
