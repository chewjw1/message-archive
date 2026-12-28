// SMS Archive 4.0. Apache-2.0.
package sms.backup.plus.service;

import com.sun.mail.imap.protocol.ListInfo;
import com.sun.mail.imap.protocol.MailboxInfo;
import java.util.*;

/** The comparison index and the read-only catalog must reject the same truncated views. */
final class GmailFolders {
    static final String[] NAMES={"All Mail","Spam","Trash"};
    private static final String[] FLAGS={"\\All","\\Junk","\\Trash"};
    private static final long MAX_UID=0xffffffffL;
    final Set<String> visible=new HashSet<>();
    final Set<String> listed=new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
    final String[] system=new String[3];

    GmailFolders(ListInfo[] items)throws Match.Stop{
        if(items==null)throw visibility();
        String[] fallback=new String[3];
        for(ListInfo f:items){
            if(f==null||f.name==null)throw visibility();
            listed.add(f.name);
            if(!f.canOpen)continue;
            visible.add(f.name);
            for(int i=0;i<3;i++){
                if(f.attrs!=null)for(String attr:f.attrs)if(FLAGS[i].equalsIgnoreCase(attr)){
                    if(system[i]!=null&&!system[i].equals(f.name))throw visibility();
                    system[i]=f.name;
                }
                if(f.name.equals("[Gmail]/"+NAMES[i])||f.name.equals("[Google Mail]/"+NAMES[i]))
                    fallback[i]=f.name;
            }
        }
        for(int i=0;i<3;i++){
            if(system[i]==null)system[i]=fallback[i];
            if(system[i]==null||system[i].isEmpty()||system[i].contains("\r")||system[i].contains("\n")
                    ||system[i].equalsIgnoreCase("SMS")||system[i].equalsIgnoreCase("Call log"))throw visibility();
        }
        if(new HashSet<>(Arrays.asList(system)).size()!=3)throw visibility();
    }

    static Match.Stop visibility(){
        return new Match.Stop("Show All Mail, Spam and Trash in Gmail’s IMAP settings. Check for new items again.");
    }

    static int count(MailboxInfo m)throws Match.Stop{
        if(m==null||m.uidNotSticky||m.uidvalidity<=0||m.uidvalidity>MAX_UID||
                m.total<0||m.uidnext<=m.total||m.uidnext>MAX_UID)
            throw new Match.Stop("Gmail did not provide stable message IDs. Scan stopped.");
        return m.total;
    }

    // Gmail's maxFolderSize is account-wide. A larger All Mail result rules
    // out that smaller cap on a label. A boundary by itself proves nothing.
    // https://developers.google.com/workspace/gmail/api/reference/rest/v1/ImapSettings
    static void checkLimit(int count,int all)throws Match.Stop{
        if(count<0||all<0)throw visibility();
        if(count>=all&&(count==1000||count==2000||count==5000||count==10000))
            throw new Match.Stop(String.format(Locale.US,
                "Gmail showed exactly %,d emails. Turn off IMAP folder size limits and check again.\n"+
                "If limits are off, wait for the folder count to change. No uploads until the check passes.",count));
    }
}
