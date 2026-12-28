// Modified for SMS Backup+ Private 1, including selected upstream Android compatibility fixes. See CHANGELOG.md.
package sms.backup.plus.mail;

import android.content.ContentResolver;
import android.net.Uri;
import android.provider.Telephony;
import android.text.TextUtils;
import android.util.Log;

import androidx.annotation.NonNull;

import com.fsck.k9.mail.Address;
import com.fsck.k9.mail.BodyPart;
import com.fsck.k9.mail.MessagingException;
import com.fsck.k9.mail.internet.MimeBodyPart;
import com.fsck.k9.mail.internet.TextBody;
import sms.backup.plus.Consts;
import sms.backup.plus.MmsConsts;
import sms.backup.plus.preferences.AddressStyle;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static sms.backup.plus.App.TAG;
import static sms.backup.plus.Consts.MMS_PART;

class MmsSupport {

    private final PersonLookup personLookup;
    private final ContentResolver resolver;

    MmsSupport(@NonNull ContentResolver resolver, @NonNull PersonLookup personLookup) {
        this.resolver = resolver;
        this.personLookup = personLookup;
    }

    static class MmsDetails {
        public final boolean inbound;
        public final PersonRecord sender;
        public final List<PersonRecord> recipients;
        public final List<String> rawAddresses;

        public MmsDetails(boolean inbound,
                          PersonRecord sender,
                          @NonNull List<PersonRecord> recipients,
                          List<String> rawAddresses) {

            this.inbound = inbound;
            this.sender = sender;
            this.recipients = recipients;
            this.rawAddresses = rawAddresses;
        }

        public boolean isEmpty() {
            return recipients.isEmpty();
        }

        public PersonRecord getSender() {
            return sender;
        }

        public List<PersonRecord> getRecipients() {
            return recipients;
        }

        public Address[] getRecipientAddresses(AddressStyle style) {
            List<Address> recipientAddresses = new ArrayList<>(recipients.size());
            for (PersonRecord recipient : recipients) {
                recipientAddresses.add(recipient.getAddress(style));
            }

            return recipientAddresses.toArray(new Address[0]);
        }

        public PersonRecord getRecipient() {
            return recipients.get(0);
        }

        public String getFirstRawAddress() {
            if (rawAddresses.size() == 0) {
                return  "Unknown";
            }

            return rawAddresses.get(0);
        }
    }

    public MmsDetails getDetails(Uri mmsUri, AddressStyle style, Map<String, String> msgMap) {

        return getDetails(MmsSnapshot.readRecipients(resolver,Uri.withAppendedPath(mmsUri, "addr")),msgMap);
    }

    MmsDetails getDetails(List<MmsSnapshot.Recipient> source, Map<String, String> msgMap) {

        boolean inbound = true;
        List<PersonRecord> recipients = new ArrayList<PersonRecord>();
        PersonRecord sender = null;

        List<String> rawAddresses = new ArrayList<>();

        for (MmsSnapshot.Recipient recipient : source) {
            final String address = recipient.address;

            rawAddresses.add(address);

            // https://stackoverflow.com/questions/52186442/how-to-get-phone-numbers-of-mms-group-conversation-participants
            String PduHeadersFROM  = "137";
            String PduHeadersTO  = "151";
            String PduHeadersCC  = "130"; // https://android.googlesource.com/platform/frameworks/opt/mms/+/4bfcd8501f09763c10255442c2b48fad0c796baa/src/java/com/google/android/mms/pdu/PduHeaders.java

            String type = recipient.role;
            if (TextUtils.isEmpty(address) || MmsConsts.INSERT_ADDRESS_TOKEN.equals(address)) continue;
            if (PduHeadersFROM.equals(type)) {
                PersonRecord record = personLookup.lookupPerson(address);
                sender = record;
            } else if (PduHeadersTO.equals(type) || PduHeadersCC.equals(type)) {
                PersonRecord record = personLookup.lookupPerson(address);
                recipients.add(record);
            } else {
                Log.w(TAG, "New logic for to/from did not work, falling back to old logic");

                if (MmsConsts.INSERT_ADDRESS_TOKEN.equals(address)) {
                    inbound = false; // probably not the best way to determine if a message is inbound or outbound (legacy logic)
                } else {
                    PersonRecord record = personLookup.lookupPerson(address);
                    recipients.add(record);
                }
            }
        }

        // If neither of these are true, then the legacy logic will give us a fallback value.
        if (Integer.parseInt(msgMap.get(Telephony.BaseMmsColumns.MESSAGE_BOX)) == Telephony.BaseMmsColumns.MESSAGE_BOX_INBOX) {
            inbound = true;
        } else if (Integer.parseInt(msgMap.get(Telephony.BaseMmsColumns.MESSAGE_BOX)) == Telephony.BaseMmsColumns.MESSAGE_BOX_SENT) {
            inbound = false;
        }

        // Strip recipient if it's also the sender. Ensures that incoming messages in RCS threads
        // between 2 people don't include your own phone number, so that the thread doesn't get split.
        if (sender != null) {
            List<PersonRecord> recipientsWithoutSender = new ArrayList<>();

            for (PersonRecord recipient : recipients) {
                if (!recipient.getId().equals(sender.getId())) {
                    recipientsWithoutSender.add(recipient);
                }
            }

            recipients = recipientsWithoutSender;
        }

        return new MmsDetails(inbound, sender, recipients, rawAddresses);
    }

    public List<BodyPart> getMMSBodyParts(final Uri uriPart) throws MessagingException {
        return getMMSBodyParts(MmsSnapshot.readParts(resolver,uriPart));
    }

    List<BodyPart> getMMSBodyParts(List<MmsSnapshot.Part> source) throws MessagingException {
        final List<BodyPart> parts = new ArrayList<>();
        for (MmsSnapshot.Part part : source) {
            if (part.inlineText()) {
                parts.add(new MimeBodyPart(new TextBody(part.text), part.type));
            } else if (!part.layout()) {
                final Uri partUri = Uri.withAppendedPath(Consts.MMS_PROVIDER, MMS_PART + "/" + part.id);
                parts.add(Attachment.createPartFromUri(resolver, partUri, part.filename, part.type));
            }
        }
        return parts;
    }
}
