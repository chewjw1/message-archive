// SMS Backup+ Private 3.8. Apache-2.0.
package sms.backup.plus.service;

import com.fsck.k9.mail.Message;
import org.json.JSONArray;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import sms.backup.plus.mail.MmsSnapshot;

/** Backup-only metadata. Leave the 3.x MIME payload intact for duplicate checks. */
final class MmsEnvelope {
    private MmsEnvelope() {}
    private static String encoded(String text) throws Device.Large {
        if(text.length()>32768)throw new Device.Large();
        return Base64.getEncoder().encodeToString(text.getBytes(StandardCharsets.UTF_8));
    }

    // Numbered ASCII segments avoid line folding ambiguities and header injection.
    // Concatenating values in numerical order and decoding UTF-8 recovers the source.
    private static void chunks(Message message,String name,String encoded) throws Exception {
        for(int i=0;i<encoded.length();i+=720) {
            message.setHeader(i==0?name:name+"-"+(i/720+1),
                    encoded.substring(i,Math.min(i+720,encoded.length())));
        }
    }

    static String apply(Message message,MmsSnapshot snapshot) throws Exception {
        JSONArray recipients=new JSONArray(),sequence=new JSONArray();
        for(MmsSnapshot.Recipient address:snapshot.recipients){
            recipients.put(new JSONArray().put(address.role).put(address.address));
        }
        int layouts=0;
        for(MmsSnapshot.Part part:snapshot.parts){
            if(part.layout()){layouts++;continue;}
            // Indexed in the same order as the serialized MIME parts. Empty = unknown.
            sequence.put(part.sequence);
        }
        String subject=encoded(snapshot.subject),roles=encoded(recipients.toString()),order=encoded(sequence.toString());
        chunks(message,"X-Archive-MMS-Subject-B64",subject);
        chunks(message,"X-Archive-MMS-Roles-B64",roles);
        chunks(message,"X-Archive-MMS-Sequence-B64",order);
        if(layouts!=0)message.setHeader("X-Archive-MMS-SMIL-Skipped",Integer.toString(layouts));
        String metadata=Match.sha("mms-v1\n"+subject+"\n"+roles+"\n"+order+"\n"+layouts);
        message.setHeader("X-Archive-MMS-Metadata-SHA256",metadata);
        return metadata;
    }
}
