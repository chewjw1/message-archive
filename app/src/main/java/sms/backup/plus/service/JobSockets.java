// SMS Backup+ Private 3.8. Apache-2.0.
package sms.backup.plus.service;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import java.io.*;
import java.util.*;
import java.net.*;
import javax.net.SocketFactory;

/** Track each raw socket for this attempt, including optional parallel sessions. JavaMail wraps it in TLS and verifies
 * the host normally. Never change the process-wide network or TLS factory. */
final class JobSockets extends SocketFactory implements Closeable {
    private SocketFactory source=SocketFactory.getDefault();
    private final List<Socket> opened=new ArrayList<>();
    private boolean stopped;
    volatile Network network;
    synchronized JobSockets forJob(Context c,Network assigned,boolean unmetered)throws IOException{
        ConnectivityManager cm=c.getSystemService(ConnectivityManager.class);
        Network n=assigned!=null?assigned:cm.getActiveNetwork();
        NetworkCapabilities nc=n==null?null:cm.getNetworkCapabilities(n);
        if(nc==null||!nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)||
            (unmetered&&!nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)))
            throw new SocketException("Waiting for an eligible connection");
        if(stopped||network!=null&&!network.equals(n))throw new SocketException("Network changed");
        source=n.getSocketFactory();network=n;
        if(source==null)throw new SocketException("Network unavailable");
        return this;
    }
    // Login attempts are serialized on the producer. A failed TLS handshake
    // can leave a raw socket behind before IMAPProtocol even returns an object.
    synchronized List<Socket> beforeLogin(){return new ArrayList<>(opened);}
    void failedLogin(List<Socket> prior){
        List<Socket> abandoned;
        synchronized(this){
            abandoned=new ArrayList<>(opened);
            abandoned.removeAll(prior);
            opened.removeAll(abandoned);
        }
        close(abandoned);
    }
    @Override public Socket createSocket()throws IOException{
        SocketFactory factory;
        synchronized(this){
            opened.removeIf(Socket::isClosed);
            if(stopped||opened.size()>=UploadPool.MAX)throw new SocketException("Session closed");
            factory=source;
        }
        Socket socket=factory.createSocket();
        synchronized(this){
            if(!stopped&&opened.size()<UploadPool.MAX){opened.add(socket);return socket;}
        }
        socket.close();throw new SocketException("Session closed");
    }
    // JavaMail connects the raw socket itself with its configured timeout.
    // Refuse any untracked connection path.
    @Override public Socket createSocket(String host,int port)throws IOException{throw new SocketException("Use an unconnected socket");}
    @Override public Socket createSocket(String host,int port,InetAddress local,int p)throws IOException{throw new SocketException("Use an unconnected socket");}
    @Override public Socket createSocket(InetAddress host,int port)throws IOException{throw new SocketException("Use an unconnected socket");}
    @Override public Socket createSocket(InetAddress host,int port,InetAddress local,int p)throws IOException{throw new SocketException("Use an unconnected socket");}
    private synchronized List<Socket> release(){
        stopped=true;
        List<Socket> copy=new ArrayList<>(opened);
        opened.clear();
        return copy;
    }
    private static void close(List<Socket> items){for(Socket s:items)try{s.close();}catch(IOException ignored){}}
    // JobService and notification callbacks must never wait for socket I/O.
    void cancel(){List<Socket> s=release();if(!s.isEmpty())new Thread(()->close(s),"archive-disconnect").start();}
    @Override public void close(){close(release());}
}
