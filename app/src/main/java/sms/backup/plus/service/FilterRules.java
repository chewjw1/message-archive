// SMS Backup+ Private 3, Apache-2.0. Deterministic, local text classification.
package sms.backup.plus.service;

import java.text.Normalizer;
import java.util.*;
import java.util.regex.Pattern;

/** No message or sender is logged or sent to a service for classification. */
final class FilterRules {
    enum Reason {
        LOGIN("One-time sign-in codes","Verification, login and authentication codes"),
        CAMPAIGN("Political outreach","Campaigns, political polls and bulk donation appeals"),
        PROMO("Marketing & deals","Promotional offers, coupons and advertising"),
        REPLY("Opt-out replies","Standalone STOP replies to short codes or automated senders"),
        DELIVERY("Order & delivery updates","Routine tracking and shipping notifications"),
        PICKUP("Pickup codes","Package lockers and order collection codes"),
        BULLETIN("Bulk texts & opt-out notices","Subscription notices, surveys and automated service footers"),
        FINANCE("Routine trades & transfers","Optional. Skip automated trade and bank transfer confirmations. Keep fraud alerts."),
        STRICT("Other short codes & opt-outs","Optional. Skip remaining unprotected incoming texts with a short code or opt-out footer. May hide useful notices."),
        // Keep the first nine bit positions stable when reading saved 3.2 settings.
        RETURN_OFFER("Return-visit offers","Discounts or BOGO offers paired with a request to come back"),
        REAL_ESTATE("Real estate pitches","Buyer questionnaires and cash offers. Add your agent to Always keep."),
        BLANK("Blank texts","Spaces or invisible characters only. Messages with attachments stay eligible."),
        // Append new choices after all twelve v3.3 flags. Earlier flags never shift.
        DISCOUNT("Discount promotions","Sales pitches with an offer and shopping language, even without an opt-out line"),
        ACTIVITY("Event & activity ads","Camp, class and event promotions with sign-up or sales language"),
        REPEAT("Repeated automated texts","Keep the first copy. Skip identical automated texts from the same sender for five minutes."),
        TRAVEL("Routine travel reminders","Optional. Skip routine check-in, boarding and departure reminders. Keep schedule changes and boarding passes."),
        // Earlier saved switches retain their original bit positions.
        SAVE_REPLY("Reply YES to save","Skip direct promotional texts that ask you to reply YES to save, even without a link or discount amount."),
        BLOCK("Blocked sender",""), WORD("Blocked phrase","");
        final String label,detail;
        Reason(String name,String line){label=name;detail=line;}
        int bit(){return 1<<ordinal();}
    }
    static final int ALL=(1<<Reason.BLOCK.ordinal())-1;
    static final int NEW_33=Reason.RETURN_OFFER.bit()|Reason.REAL_ESTATE.bit()|Reason.BLANK.bit();
    static final int NEW_34=Reason.DISCOUNT.bit()|Reason.ACTIVITY.bit()|Reason.REPEAT.bit()|Reason.TRAVEL.bit();
    static final int DEFAULT=ALL&~(Reason.FINANCE.bit()|Reason.STRICT.bit()|Reason.TRAVEL.bit());
    final int mask;
    final Set<String> trusted,blocked,phrases;
    final List<Pattern> terms=new ArrayList<>();
    private static Pattern p(String s){return Pattern.compile(s);}
    private static final Pattern SPACE=p("[\\s\\p{Z}]+");
    private static final Pattern SHORT=p("[0-9]{3,6}");
    private static final Pattern SENDER=p("[+()0-9 .-]+");
    private static final Pattern NON_DIGIT=p("[^0-9]");
    private static final Pattern CODE=p("(?<![a-z0-9])(?:[0-9]{4,8}|[0-9]{3}[- ][0-9]{3}|(?=[a-z0-9]{4,10}(?![a-z0-9]))(?=[a-z0-9]*\\d)(?=[a-z0-9]*[a-z])[a-z0-9]{4,10})(?![a-z0-9])");
    private static final Pattern AUTH=p("\\b(?:otp|2fa|mfa|passcode|(?:security|login|log[ -]?in|sign[ -]?in|authentication|verification|validation|one[ -]?time|two[ -]?factor|temporary) (?:password|code|pin|passcode|token)|code (?:to|for) (?:verify|log in|sign in)|do not share (?:this|your|the) code|never share (?:this|your|the) code)\\b");
    // A phone may replace the digits before the message reaches the provider.
    private static final Pattern MASKED=p("\\b(?:otp|code|passcode|pin|password)\\b.{0,18}(?:[x*•]{4,10}|\\[[-a-z0-9_: ]{0,30}otp[-a-z0-9_: ]{0,20}\\]|\\[(?:hidden|redacted|masked)\\])|(?:^| )@[a-z0-9.-]+\\.[a-z]{2,} +#(?:\\[|[0-9*])");
    private static final Pattern WARNING=p("\\b(?:(?:don['’]?t|never|do not) (?:ever )?(?:share|give|send|tell|provide|forward|disclose|read) (?:it|this|your|the|that)(?: (?:security |verification )?code)?|(?:we|will) (?:will )?never (?:ask|call|request|contact))\\b");
    private static final Pattern TOKEN=p("\\b(?:code|otp|passcode|pin|one[ -]?time password)\\b");
    private static final Pattern AUTH_MORE=p("\\b(?:otp|one[ -]?time|two[ -]?(?:step|factor)|2[ -]?step|verification|verify (?:your )?(?:login|identity|account)|auth(?:entication)?|sign[ -]?in|log[ -]?in|access)\\b.{0,28}\\b(?:code|token|otp|passcode|password|pin)\\b|\\b(?:use|enter) (?:the |this )?code\\b.{0,60}\\b(?:to (?:verify|continue|access|confirm|sign|log)|valid for|expires? in)\\b|\\b(?:c[oó]digo (?:de )?(?:verificaci[oó]n|seguridad)|clave temporal)\\b");
    private static final Pattern SPLIT_CODE=p("(?<![a-z0-9])(?:[0-9][ .-]){3,7}[0-9](?![a-z0-9])|(?<![a-z0-9])[0-9]{2}[- ][0-9]{2}[- ][0-9]{2}(?![a-z0-9])");
    private static final Pattern GENERIC_CODE=p("\\byour (?:[a-z0-9.-]+ ){0,3}code (?:is|for)\\b");
    private static final Pattern OTHER_CODE=p("\\b(?:door|entry|gate|garage|building|alarm|access|lockbox|keypad|coupon|discount|promo|promotional|referral|invite|gift) (?:code|pin|passcode)\\b");
    private static final Pattern SINGLE=p("(?:\\bstop(?:all)?\\b|unsubscribe|cancel subscription|opt[ -]?out)[.!]?");
    private static final Pattern FOOTER=p("\\b(?:(?:reply(?: with)?|text|send|respond(?: with)?)[: ,=-]+[\"']?stop(?:all)?\\b|stop(?:[ :=/-]*(?:to|2)[ :=/-]*|[ :=/-]+)(?:end|cancel|opt[ -]?out|quit|unsub(?:scribe)?)|opt[ -]?out|unsub(?:scribe)?|msg(?:s| and data| & data)? rates|msg ?& ?data|(?:text|reply) help for help)\\b");
    private static final Pattern LINK=p("https?://|www\\.|\\b[a-z0-9.-]+\\.(?:us|com|org|net|co|io|me|ly|link|info|vote|to|win|cc|xyz)/");
    private static final Pattern IMPORTANT=p("\\b(?:fraud|suspicious|was this you|transaction (?:of|at|for)|transfer (?:of|from|to)|sent you [$]|unauthori[sz]ed|declined|transaction alert|balance (?:is|alert|below)|available balance|did you (?:make|authorize|attempt)|bank alert|account alert|withdrawal|deposit(?:ed)?|payment (?:of|due|received|posted|confirmation|successful)|paid (?:you|on)|(?:charged|purchase) (?:of|at)|was charged|card ending|ending in|bank statement|statement (?:is|ready|available)|refund(?:ed|s)?|reimburse(?:d|ment)|receipt|invoice|order confirmation|thank(?:s| you) for (?:your )?(?:order|purchase|payment)|reservation|appointment|prescription|pharmacy|refill|medical|clinic|hospital|dentist|doctor|healthcare|patient|mychart|school|teacher|student|attendance|absen(?:t|ce)|daycare|district|parent(?:square)?|classroom|bus route|boarding pass|emergency|weather alert)\\b");
    private static final Pattern PROTECT=p("\\b(?:security alert|unusual activity|new (?:device|login|sign[ -]?in)|password (?:reset|changed)|verify (?:this|the) (?:transaction|activity)|not you|didn['’]?t (?:authorize|request|recognize)|not (?:make|recognize|authorize)|locked|blocked|dispute|overdraft|low balance|past due|due (?:on|by|date)|bill (?:is|due|ready)|auto[ -]?pay|payment failed|failed (?:payment|transfer)|cancell?ed|reversal|reversed|returned|action required|itinerary|train delay|bus (?:stop|schedule|delay|route)|route[s]? .{0,32}(?:driver|schedule)|driver .{0,50}routes?|campus|dismissal|field trip|pediatric\\w*|appt|rx|vaccine|outage|evacuat\\w*|tornado|shelter|safety alert|missing child)\\b");
    private static final Pattern ROUTINE=p("\\b(?:bank transfer|electronic (?:funds? |bank )?transfer|funds? transfer|wire transfer|transfer (?:of|was|has|to|from|completed|posted|processed)|ach (?:credit|debit|transfer)|(?:buy|sale|sell|purchase|trade) of [$] ?[0-9]+|(?:buy|sell|trade) order|order (?:has been |was )?(?:executed|filled)|(?:bought|sold) [0-9]+(?:\\.[0-9]+)? shares)\\b");
    private static final Pattern ACCOUNT=p("\\b(?:account|acct|portfolio|brokerage|investment|transaction|electronic bank transfer|bank account|ending in|shares|order filled)\\b");
    private static final Pattern MONEY=p("(?:[$] ?[0-9]|\\b(?:executed|filled|processed|completed|posted|credited|debited|bought|sold)\\b)");
    private static final Pattern EXCEPT_FINANCE=p("\\b(?:fraud|suspicious|unauthori[sz]ed|declined|was this you|did you|refun\\w*|failed|pending|(?<!stop to )cancel\\w*|statement|receipt|invoice|disput\\w*|denied|reverse\\w*|reject\\w*|hold|warning|if (?:this|it|you)|confirm (?:this|your)|reply (?:y|yes|no)|call (?:us|now|immediately)|not (?:you|yours)|recognize|prevent|verify|verification|security)\\b");
    private static final Pattern BOX=p("\\b(?:locker|pick[ -]?up|collect (?:it|your)|collection (?:code|pin)|delivery code|parcel|package|access point)\\b");
    private static final Pattern PIN=p("\\b(?:pin|passcode|otp|code|barcode|bar code|qr|password)\\b");
    private static final Pattern POLITICS=p("\\b(?:polling|ballot|vote|voters?|voting|election|campaign|republicans?|democrats?|democratic|gop|congress(?:ional)?|senat(?:e|or)|governor|political|president(?:ial)?|candidate|super pac|rnc|dnc|maga|actblue|winred|trump)\\b");
    private static final Pattern CAMPAIGN_LINK=p("\\b(?:[a-z0-9-]+\\.)*(?:actblue\\.com|winred\\.com|gop\\.com|democrats\\.org)/");
    private static final Pattern ASK=p("\\b(?:donat(?:e|ion|ing)|fundrais(?:ing|er)|chip in|pitch in|contribut(?:e|ion)|rush|give|poll|survey|respond|donor|deadline|sign (?:our|the)|join (?:us|our)|pledge|endorse|vote (?:for|now|early)|match(?:ed)?|can we count on)\\b");
    private static final Pattern PLEDGE=p("\\b(?:chip in|donate|contribute|rush|pitch in|make a (?:gift|donation|contribution))\\b.{0,40}(?:[$]\\s?[0-9]|matched|midnight)|\\b(?:our|your) (?:fundraising|campaign) (?:goal|deadline)\\b");
    private static final Pattern DEAL=p("\\b(?:coupon|promo(?:tional)? code|flash sale|limited[ -]time|exclusive (?:deal|offer|sale)|clearance|last chance|sale (?:ends|starts|now)|free (?:shipping|gift|trial)|buy one|get one|bogo|special offer|shop now|save (?:up to )?[$0-9]|extra [0-9]|black friday|cyber monday|deal of the day)|(?:\\d+\\s*%|\\$\\d+)\\s*off\\b");
    private static final Pattern CTA=p("\\b(?:shop|order now|buy|purchase|redeem|offer|claim|expires?|ends?|today only|use code|save|free|reply|apply now|join now|sale)\\b");
    private static final Pattern BULK=p("\\b(?:free|discount|promotion|deals?|offers?|savings|rewards?|save|sale|promo|specials|clearance|bonus|join|giveaway|cash back|membership|prize|online only|exclusive|prices)\\b");
    private static final Pattern OUTREACH=p("\\b(?:reelect|re-elect|running for|on the ballot|governor|congress|primary election|election day|voter (?:registration|record|turnout)|flip (?:the|this)|red wave|blue wave|endorsement|voting plan|down[ -]?ballot|swing state|rally|canvass|grassroots|pac|rsvp to vote|turn out to vote)\\b");
    private static final Pattern APPEAL=p("\\b(?:chip in|donate|rush [$]|pitch in|matching (?:funds|gift)|fundraising|contribution|make a gift|donation|we need your (?:help|support)|will you (?:give|support|vote)|stand with|match your (?:gift|donation)|take (?:our|the|this) poll|support our|sign (?:the|our) petition|can (?:i|we) count on you)\\b");
    private static final Pattern AD=p("\\b(?:new arrivals?|early access|[0-9]+x points|coupon|deals?|rewards?|offers?|loyalty|redeem|sale|presale|discounts?|prizes?|winner|giveaway|buy now|apply now|last (?:day|call|hours)|shop (?:our|the|today)|free (?:gift|trial)|only today|congrats|exclusive|savings|bonus|today only|selling (?:your|the)|cash offer|pre[ -]?approved|pre[ -]?qualified|loan offer|lower (?:your )?rate|guaranteed approval|limited (?:spots|supply)|restocked|back in stock|act now|special pricing|save big|save on)\\b|\\d+ ?% (?:discount|savings|back)");
    private static final Pattern SOLICIT=p("\\b(?:cash (?:offer|buyer)|interested in (?:selling|a cash offer)|looking to buy|would you (?:consider|be open to) selling)\\b.{0,75}\\b(?:house|home|property|land|as[ -]?is|address|closing costs)\\b|\\b(?:claim|collect) (?:your |a )?(?:cash |free )?(?:prize|reward|gift card|winnings)\\b");
    private static final Pattern OPT_ONLY=p("^(?:(?:[a-z0-9.-]+ ){0,3}[a-z0-9.-]+: )?(?:to (?:unsubscribe|opt[ -]?out|stop (?:receiving )?(?:texts|messages))[, ]+)?(?:reply(?: with)?|text|send)[: ,=-]+[\"']?stop\\b|^(?:you (?:have |are |were )?(?:now |successfully )?(?:been )?(?:unsubscribed|subscribed|opted (?:in|out))|no (?:more|further) (?:texts|messages)|(?:stop|unsub)(?:2| to )(?:end|quit|opt[ -]?out))\\b");
    private static final Pattern AUTOMATED=p("\\b(?:take (?:a|our|the|this) (?:short |quick )?survey|rate (?:your|our) (?:experience|visit|service)|feedback|how (?:was|did) (?:your|we)|tell us (?:how|about)|join (?:the|our) list|text alerts|text club|recurring (?:automated )?(?:texts|messages)|msg (?:freq|frequency)|msg ?& ?data|msgs? (?:per|and data)|help for help|service updates|welcome to|subscription confirmed|you (?:are|have) (?:now )?(?:opted in|subscribed))\\b");
    private static final Pattern SHIP=p("\\b(?:order|package|delivery|delivered|parcel|shipment|shipping|tracking|courier|driver|dasher|picking up|on its way|out for delivery)\\b");
    private static final Pattern UPDATE=p("\\b(?:shipped|ready|out for delivery|track(?:ing)?|delivered|estimated|arriving|arrives?|dropped off|delivery update|is on the way|on its way|has arrived|en route|on the way to you|is preparing|will arrive|pickup time)\\b");
    private static final Pattern TEMPLATE=p("\\b(?:your|our)\\b|\\b(?:ups|fedex|usps|amazon|doordash|instacart)\\b");
    static String normalize(String s){
        if(s==null||s.isEmpty())return "";
        String a=Normalizer.normalize(s,Normalizer.Form.NFKC).toLowerCase(Locale.ROOT)
                .replace('\u2019','\'').replace('\u2011','-').replace('\u2010','-')
                .replace('\u2018','\'').replace('\u201c','"').replace('\u201d','"')
                .replace("\u200b","").replace("\ufeff","").replace("\u2060","").replace("\u00ad","");
        return SPACE.matcher(a).replaceAll(" ").trim();
    }
    static String who(String a){
        String v=normalize(a);
        if(v.startsWith("tel:"))v=v.substring(4);
        if(SENDER.matcher(v).matches()){
            v=NON_DIGIT.matcher(v).replaceAll("");
            if(v.length()==11&&v.startsWith("1"))v=v.substring(1);
        }
        return v;
    }
    static Set<String> inputs(String s,boolean numbers){
        Set<String> r=new LinkedHashSet<>();
        for(String line:s.split("\\r?\\n")){
            String a=numbers?who(line):normalize(line);
            if(!a.isEmpty())r.add(a);
        }
        return r;
    }
    FilterRules(int mask,String allow,String deny,String words){
        this.mask=mask&ALL;trusted=inputs(allow,true);blocked=inputs(deny,true);phrases=inputs(words,false);
        for(String w:phrases)terms.add(p("(?<![\\p{L}\\p{N}])"+Pattern.quote(w)+"(?![\\p{L}\\p{N}])"));
    }
    private Reason choose(Reason reason){return (mask&reason.bit())!=0?reason:null;}
    static boolean sensitive(String body){
        String b=normalize(body);
        return AUTH.matcher(b).find()||AUTH_MORE.matcher(b).find()||MASKED.matcher(b).find()||
            (TOKEN.matcher(b).find()&&(WARNING.matcher(b).find()||CODE.matcher(b).find()||SPLIT_CODE.matcher(b).find()));
    }
    // Only skip content known to be blank. A missing provider body can mean lost
    // access. The existing unreadable-item checks must still handle that case.
    static boolean onlySpacing(String body){
        if(body==null||body.isEmpty())return false;
        for(int pos=0;pos<body.length();){
            int c=body.codePointAt(pos);
            if(!Character.isWhitespace(c)&&!Character.isSpaceChar(c)&&Character.getType(c)!=Character.FORMAT
                &&!Character.isISOControl(c)&&!(c>=0xfe00&&c<=0xfe0f)&&!(c>=0xe0100&&c<=0xe01ef))return false;
            pos+=Character.charCount(c);
        }
        return true;
    }
    static boolean isOptOut(String body){return SINGLE.matcher(normalize(body)).matches();}
    static boolean footer(String body){return FOOTER.matcher(normalize(body)).find();}
    Reason decide(Collection<String> peers,String text,boolean sent,boolean media,boolean automated){
        return decide(peers,text,sent,media,automated,false);
    }
    Reason decide(Collection<String> peers,String text,boolean sent,boolean media,boolean automated,boolean multiRecipient){
        if(peers.isEmpty())return null;
        boolean denied=true,shortCode=false;
        for(String a:peers){
            String n=who(a);
            if(trusted.contains(n))return null;
            denied&=blocked.contains(n);
            shortCode|=SHORT.matcher(n).matches();
        }
        if(denied)return Reason.BLOCK;
        if(!media&&onlySpacing(text))return choose(Reason.BLANK);
        String b=normalize(text);
        if(b.isEmpty())return null;
        for(Pattern t:terms)if(t.matcher(b).find())return Reason.WORD;
        if(mask==0)return null;
        if(sent)return !media && peers.size()==1 && (shortCode||automated) && SINGLE.matcher(b).matches()?choose(Reason.REPLY):null;
        boolean opt=FOOTER.matcher(b).find(),url=LINK.matcher(b).find();
        boolean machine=shortCode||opt;
        // Protect media by default. Only explicit mass outreach with an opt-out or a short
        // code can route a media-bearing record to a campaign or promotion review.
        boolean important=IMPORTANT.matcher(b).find(),critical=PROTECT.matcher(b).find();
        boolean air=NoticeRules.flightNotice(b);
        boolean protect=critical||air;
        if(!media){
            boolean token=TOKEN.matcher(b).find();
            boolean security=token&&WARNING.matcher(b).find()&&(!important&&!protect||b.contains("this code")||b.contains("otp")||CODE.matcher(b).find());
            boolean auth=AUTH.matcher(b).find()||AUTH_MORE.matcher(b).find();
            boolean masked=(token||b.indexOf('@')>=0)&&MASKED.matcher(b).find();
            if(!important&&!protect&&BOX.matcher(b).find() && PIN.matcher(b).find()
                && (machine||url||TEMPLATE.matcher(b).find()||CODE.matcher(b).find()))return choose(Reason.PICKUP);
            if(!OTHER_CODE.matcher(b).find() && (security || masked ||
                    ((auth||(!important&&!protect&&GENERIC_CODE.matcher(b).find())) &&
                        (CODE.matcher(b).find()||SPLIT_CODE.matcher(b).find()))))
                return choose(Reason.LOGIN);
            if(machine&&ROUTINE.matcher(b).find()&&ACCOUNT.matcher(b).find()&&MONEY.matcher(b).find()){
                if(protect||EXCEPT_FINANCE.matcher(b).find())return null;
                return choose(Reason.FINANCE);
            }
        }
        boolean directText=!media&&!multiRecipient&&peers.size()==1;
        // Travel is opt-in. Examine this before the broader flight protection.
        if(directText&&NoticeRules.trip(b,air)){
            if(NoticeRules.protectedTrip(b))return null;
            if(!critical&&NoticeRules.routine(b,machine,url))return choose(Reason.TRAVEL);
        }
        if(important||protect||(media&&!machine))return null;
        if(machine&&ACCOUNT.matcher(b).find()&&MONEY.matcher(b).find()&&EXCEPT_FINANCE.matcher(b).find())return null;
        if(directText&&choose(Reason.SAVE_REPLY)!=null&&NoticeRules.replySave(b))return Reason.SAVE_REPLY;
        // Signals for political outreach and advertising must be present together with bulk context.
        if((PLEDGE.matcher(b).find()&&opt)||
           (OUTREACH.matcher(b).find()&&(opt||shortCode&&url||url&&APPEAL.matcher(b).find()))||
           (APPEAL.matcher(b).find()&&(opt||shortCode&&url))||
           (CAMPAIGN_LINK.matcher(b).find()&&(opt||shortCode||ASK.matcher(b).find()))||
           (POLITICS.matcher(b).find()&&(machine||url)&& (ASK.matcher(b).find()||opt)))
            return choose(Reason.CAMPAIGN);
        if(directText&&choose(Reason.ACTIVITY)!=null&&NoticeRules.activity(b,machine,url))return Reason.ACTIVITY;
        boolean promo=(AD.matcher(b).find()&&(opt||shortCode&&url))||
            (SOLICIT.matcher(b).find()&&(machine||url))||
            (DEAL.matcher(b).find()&&(machine||url||b.contains("reply")&&b.contains("purchase")))||
            (BULK.matcher(b).find()&&CTA.matcher(b).find()&&(opt||shortCode||url||b.contains("purchase")&&b.contains("reply")));
        // Preserve 3.2 attribution for offers already recognized by the general rule.
        if(promo&&choose(Reason.PROMO)!=null)return Reason.PROMO;
        if(directText){
            if(OutreachRules.returnOffer(b))return choose(Reason.RETURN_OFFER);
            if(choose(Reason.REAL_ESTATE)!=null&&OutreachRules.realEstate(b))return Reason.REAL_ESTATE;
            if(choose(Reason.DISCOUNT)!=null&&NoticeRules.discount(b,url))return Reason.DISCOUNT;
        }
        if(promo)return null;
        if(!media && SHIP.matcher(b).find() && ((shortCode&&opt) ||
            (UPDATE.matcher(b).find()&&(machine||url&&TEMPLATE.matcher(b).find()))))
            return choose(Reason.DELIVERY);
        if(!media){
            if((machine&&OPT_ONLY.matcher(b).find()&&b.length()<=240)||
                (AUTOMATED.matcher(b).find()&&(opt||shortCode&&url))||
                (shortCode&&opt&&url))return choose(Reason.BULLETIN);
            if(machine)return choose(Reason.STRICT);
        }
        return null;
    }
}
