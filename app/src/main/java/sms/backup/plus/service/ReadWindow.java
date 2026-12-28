// SMS Backup+ Private 3.19. Apache-2.0.
package sms.backup.plus.service;

/** Start small. Expand only after a quick range, and shrink after a stall.
 * A single cold start never speculatively requests two MiB. */
final class ReadWindow {
    static final int MAX=2*1024*1024;
    private int count=LetterReader.CHUNK;
    int next(){return count;}
    void received(int bytes,long nanos){
        if(nanos>=1_500_000_000L)count=Math.max(LetterReader.CHUNK,count/2);
        else if(bytes==count&&nanos>=0&&nanos<650_000_000L)count=Math.min(MAX,count*2);
    }
}
