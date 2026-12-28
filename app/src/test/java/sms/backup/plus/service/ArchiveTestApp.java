// Synthetic key lives only in the JVM test application. Apache-2.0.
package sms.backup.plus.service;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
public final class ArchiveTestApp extends sms.backup.plus.App implements SealedFields.Source {
    private final SecretKey key=new SecretKeySpec(new byte[32],"AES");
    public SecretKey localKey(){return key;}
}
