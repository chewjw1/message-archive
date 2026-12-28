// Private 3.1. Password-protected recovery of duplicate evidence for the same Gmail account.
// Fixed schemas only. Never load a foreign SQLite database, credentials, upload plan or phone messages.
package sms.backup.plus.service;
import android.database.Cursor;
import android.database.sqlite.*;
import java.io.*;
import java.nio.ByteBuffer;
import java.security.*;
import java.util.*;
import javax.crypto.*;
import javax.crypto.spec.*;

final class IndexCopy {
    private static final int MAGIC=0x53415031, BATCH=500;
    private static final String[] TABLES={"checkpoint","seen","legacy","display_name"};
    private static final String[] FIELDS={"folder,epoch,uid,pos,recognized","slot,kind,ms,token,state","digest","digest,label,first_ms,consistent"};
    private static final String[] TYPES={"sllll","lslss","s","ssll"};
    private static final SecureRandom RAND=new SecureRandom();
    static final class Invalid extends IOException { Invalid(){super("Invalid or incomplete index");} }
    interface Progress{void rows(long n)throws IOException;}
    private static void require(boolean ok)throws Invalid{if(!ok)throw new Invalid();}
    private static SecretKey key(char[] password,byte[] salt)throws GeneralSecurityException{
        PBEKeySpec rule=new PBEKeySpec(password,salt,600000,256);
        try{
            byte[] bytes=SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(rule).getEncoded();
            try{return new SecretKeySpec(bytes,"AES");}finally{Arrays.fill(bytes,(byte)0);}
        }finally{rule.clearPassword();}
    }
    // Separately authenticated batches keep memory use bounded even on large archives.
    private static byte[] crypt(int mode,SecretKey key,byte[] iv,int seq,byte[] plain)throws GeneralSecurityException{
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(mode,key,new GCMParameterSpec(128,iv));
        cipher.updateAAD(ByteBuffer.allocate(8).putInt(MAGIC).putInt(seq).array());
        return cipher.doFinal(plain);
    }
    private static void frame(DataOutputStream out,SecretKey key,int seq,byte[] raw)throws Exception{
        byte[] iv=new byte[12];RAND.nextBytes(iv);
        byte[] sealed=crypt(Cipher.ENCRYPT_MODE,key,iv,seq,raw);
        require(sealed.length<=4*1024*1024);
        out.writeInt(sealed.length);out.write(iv);out.write(sealed);
    }
    private static DataInputStream next(DataInputStream in,SecretKey key,int seq)throws Exception{
        int size=in.readInt();require(size>=16&&size<=4*1024*1024);
        byte[] iv=new byte[12],sealed=new byte[size];in.readFully(iv);in.readFully(sealed);
        return new DataInputStream(new ByteArrayInputStream(crypt(Cipher.DECRYPT_MODE,key,iv,seq,sealed)));
    }
    static long save(Index index,String account,char[] pw,OutputStream stream,Progress progress)throws Exception{
        require(!account.isEmpty()&&pw.length>=12&&index.total("checkpoint")>0);
        byte[] salt=new byte[24];RAND.nextBytes(salt);
        SecretKey k=key(pw,salt);
        DataOutputStream out=new DataOutputStream(new BufferedOutputStream(stream));
        out.writeInt(MAGIC);out.write(salt);
        int seq=0;long n=0;
        SQLiteDatabase d=index.db();
        d.beginTransaction();
        try{
            ByteArrayOutputStream raw=new ByteArrayOutputStream(90000);
            DataOutputStream b=new DataOutputStream(raw);
            b.writeUTF(Match.sha(account));
            long[] counts=new long[TABLES.length];
            for(int a=0;a<TABLES.length;a++){counts[a]=index.total(TABLES[a]);b.writeLong(counts[a]);}
            frame(out,k,seq++,raw.toByteArray());
            for(int a=0;a<TABLES.length;a++){
                try(Cursor rows=d.rawQuery("SELECT "+FIELDS[a]+" FROM "+TABLES[a],null)){
                    long row=0;
                    while(row<counts[a]){
                        raw.reset();
                        int batch=(int)Math.min(BATCH,counts[a]-row);
                        for(int i=0;i<batch;i++){
                            require(rows.moveToNext());
                            for(int col=0;col<TYPES[a].length();col++){
                                if(TYPES[a].charAt(col)=='l')b.writeLong(rows.getLong(col));
                                else b.writeUTF(rows.isNull(col)?"":a==3&&col==1?index.fields.get("label",rows.getString(col)):rows.getString(col));
                            }
                        }
                        frame(out,k,seq++,raw.toByteArray());row+=batch;n+=batch;
                        progress.rows(n); // honor cancellation after every authenticated batch
                    }
                    require(!rows.moveToNext());
                }
            }
            frame(out,k,seq,new byte[0]);out.flush();
            d.setTransactionSuccessful();return n;
        }finally{d.endTransaction();}
    }
    static long restore(Index index,String account,char[] pw,InputStream stream,Progress progress)throws Exception{
        require(!account.isEmpty()&&pw.length>=12);
        DataInputStream in=new DataInputStream(new BufferedInputStream(stream));require(in.readInt()==MAGIC);
        byte[] salt=new byte[24];in.readFully(salt);SecretKey k=key(pw,salt);
        int seq=0;
        DataInputStream header=next(in,k,seq++);require(Match.sha(account).equals(header.readUTF()));
        long[] counts=new long[TABLES.length];
        for(int i=0;i<TABLES.length;i++){
            counts[i]=header.readLong();require(counts[i]>=0&&counts[i]<=25000000L);
        }
        require(counts[0]>0&&counts[0]<=100&&header.read()==-1);
        long n=0;
        SQLiteDatabase d=index.db();d.beginTransaction();
        try{
            for(String t:TABLES)require(index.total(t)==0);
            require(index.total("plan")==0);
            for(int a=0;a<TABLES.length;a++){
                String marks=String.join(",",Collections.nCopies(TYPES[a].length(),"?"));
                try(SQLiteStatement add=d.compileStatement("INSERT INTO "+TABLES[a]+"("+FIELDS[a]+") VALUES("+marks+")")){
                    for(long row=0;row<counts[a];){
                        DataInputStream data=next(in,k,seq++);
                        int batch=(int)Math.min(BATCH,counts[a]-row);
                        for(int i=0;i<batch;i++){
                            for(int col=0;col<TYPES[a].length();col++){
                                if(TYPES[a].charAt(col)=='l')add.bindLong(col+1,data.readLong());
                                else add.bindString(col+1,a==3&&col==1?index.fields.put("label",data.readUTF()):data.readUTF());
                            }
                            add.execute();
                        }
                        require(data.read()==-1);row+=batch;n+=batch;
                        progress.rows(n); // honor cancellation after every authenticated batch
                    }
                }
            }
            require(next(in,k,seq).read()==-1&&in.read()==-1);
            d.setTransactionSuccessful();return n;
        }finally{d.endTransaction();}
    }
}
