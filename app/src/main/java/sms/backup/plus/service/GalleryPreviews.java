// SMS Backup+ Private 3.18.1. Apache-2.0.
package sms.backup.plus.service;

import android.graphics.Bitmap;
import android.util.LruCache;
import java.util.*;
import java.util.concurrent.ExecutorService;
import static sms.backup.plus.service.History.*;

/** One gallery selection. All ordinals refer to the immutable order of this feed.
 * Hold no tiles here. A tile can be recycled and rebound while Gmail is reading. */
final class GalleryPreviews {
    static final int LOCAL=1,AHEAD=2,VISIBLE=3;
    private static final int DISK=0,NETWORK=1,READING=2,DONE=3;
    // A screen owns this, including while media classification refreshes its adapter.
    // The memory limit also counts very small bitmaps as at least 16 KiB.
    static final class Memory extends LruCache<String,Bitmap> {
        Memory(){this((int)Math.min(24L<<20,Runtime.getRuntime().maxMemory()/10));}
        Memory(int bytes){super(bytes);}
        @Override protected int sizeOf(String key,Bitmap frame){
            return Math.max(16<<10,frame.getAllocationByteCount());
        }
    }
    private static final class Job {
        final int at;
        final Threads.Item item;
        volatile int priority;
        int stage=DISK;
        Job(int pos,Threads.Item row){at=pos;item=row;}
    }
    private final MediaFeed feed;
    private final HistoryActivity screen;
    private final PreviewCache cache;
    private final String prefix;
    private final LetterReader[] readers;
    private final ExecutorService[] workers;
    private final boolean[] busy=new boolean[3];
    private final Map<Integer,Job> jobs=new LinkedHashMap<>();
    private final Map<Integer,LocalScreen.PhotoBatch> limits=new LinkedHashMap<>(32,.75f,true);
    private volatile boolean closed,manual;

    GalleryPreviews(MediaFeed feed,boolean explicit){
        this.feed=feed;screen=feed.screen;manual=explicit;
        cache=screen.thumbnails(feed.email);
        prefix=cache.generation()+"/"+feed.bit+"/";
        readers=new LetterReader[]{null,new LetterReader(screen,feed.email),new LetterReader(screen,feed.email)};
        workers=new ExecutorService[]{screen.frames,screen.primary,screen.secondary};
    }
    private boolean active(){return !closed&&cache.current()&&screen.alive(feed.token);}
    Bitmap peek(String id){return !closed&&cache.current()?screen.recent.get(prefix+id):null;}
    synchronized void allow(){
        manual=true;
        for(Job job:jobs.values())if(job.stage==DONE)job.stage=NETWORK;
    }
    void close(){
        synchronized(this){closed=true;jobs.clear();limits.clear();}
        readers[1].close();readers[2].close();
    }
    private synchronized LocalScreen.PhotoBatch budget(int position){
        int group=position/9;
        LocalScreen.PhotoBatch batch=limits.get(group);
        if(batch==null){
            if(limits.size()>=MediaFeed.KEEP*2)limits.remove(limits.keySet().iterator().next());
            limits.put(group,batch=new LocalScreen.PhotoBatch());
        }
        return batch;
    }

    // Called on the UI thread after layout. Replace obsolete work rather than
    // appending a task for every bind during a long fling.
    synchronized void update(Map<Integer,Threads.Item> rows,Map<Integer,Integer> priorities){
        if(closed||!cache.current())return;
        for(Iterator<Job> it=jobs.values().iterator();it.hasNext();){
            Job job=it.next();
            int priority=priorities.getOrDefault(job.at,0);
            if(priority==0&&job.stage!=READING){it.remove();continue;}
            if(priority==VISIBLE&&job.priority<VISIBLE&&job.stage==DONE)job.stage=NETWORK;
            job.priority=priority;
        }
        for(Map.Entry<Integer,Threads.Item> e:rows.entrySet()){
            int at=e.getKey();
            if(jobs.containsKey(at)||peek(e.getValue().id)!=null)continue;
            Job job=new Job(at,e.getValue());job.priority=priorities.get(at);jobs.put(at,job);
        }
        if(waiting(DISK)!=null)start(0);
        if(waiting(NETWORK)!=null)start(1);
    }
    private Job waiting(int stage){
        Job best=null;
        for(Job job:jobs.values()){
            if(job.stage!=stage||job.priority<=(stage==NETWORK?LOCAL:0))continue;
            if(job.priority==VISIBLE)return job;
            if(best==null||job.priority>best.priority)best=job;
        }
        return best;
    }
    // A single worker owns each IMAP connection. No disk, network, or decoding
    // under the queue lock. Only workers check network and battery status.
    private void start(int lane){
        if(closed||busy[lane])return;
        busy[lane]=true;
        workers[lane].execute(()->drain(lane));
    }
    private void drain(int lane){
        boolean disk=lane==0;
        while(true){
            boolean fast=!disk&&active()&&feed.bit==PHOTO&&!manual&&
                PreviewCache.automatic(screen)&&screen.canWarmPhotos();
            Job job;
            synchronized(this){
                job=closed||lane==2&&!fast?null:waiting(disk?DISK:NETWORK);
                if(job==null){busy[lane]=false;return;}
                job.stage=READING;
                if(!disk){
                    List<Threads.Item> nearby=new ArrayList<>();
                    for(Job j:jobs.values())if(j.stage==NETWORK&&j.priority>=VISIBLE&&nearby.size()<7)nearby.add(j.item);
                    readers[lane].hint(nearby);
                }
                if(lane==1&&fast&&waiting(NETWORK)!=null)start(2);
            }
            Bitmap frame=null;
            boolean visible=job.priority==VISIBLE,approved=manual;
            if(active()&&job.priority>0)try{
                if(disk)frame=cache.get(job.item.id,feed.bit);
                else if(feed.bit==PHOTO){
                    if(visible&&approved)frame=screen.photo(readers[lane],job.item,null);
                    else if((visible||fast&&job.priority==AHEAD)&&PreviewCache.automatic(screen))
                        frame=screen.photo(readers[lane],job.item,budget(job.at));
                }else if(visible&&approved&&feed.bit==VIDEO){
                    Letter.File file=readers[lane].local(job.item,VIDEO);
                    frame=file!=null?MediaThumb.frame(file):MediaThumb.video(new RangeVideo(readers[lane].part(job.item,VIDEO)));
                }
            }catch(Exception ignored){/* The original remains available on tap. */}
            boolean valid=active();
            synchronized(this){
                if(closed||!valid){busy[lane]=false;return;}
                if(frame!=null){
                    screen.recent.put(prefix+job.item.id,frame);
                    jobs.remove(job.at);
                }else if(job.priority==0)jobs.remove(job.at);
                else if(disk||!visible&&job.priority==VISIBLE||!approved&&manual){
                    job.stage=NETWORK;
                    if(job.priority>LOCAL){
                        if(!busy[1])start(1);
                        else if(disk&&feed.bit==PHOTO&&!manual)start(2);
                    }
                }else job.stage=DONE;
            }
            if(frame!=null){
                Bitmap result=frame;
                screen.post(feed.token,()->{
                    if(active())feed.show(job.at,job.item.id,result);
                });
                if(!disk&&active())cache.put(job.item.id,feed.bit,frame);
            }
        }
    }
}
