// SMS Backup+ Private 3.5. Local reads only. Apache-2.0.
package sms.backup.plus.service;

import java.util.regex.Pattern;

/** On normalized text for recognition only. Repeat matching compares original bodies. */
final class NoticeRules {
    private NoticeRules(){}
    private static Pattern p(String s){return Pattern.compile(s);}
    // Normalization folds case, smart quotes and whitespace. Match the sales instruction
    // without swallowing confirmations such as "reply yes to save your preferences".
    private static final Pattern REPLY_SAVE=p(
        "\\breply(?: with)?[ :,-]+[\"']?yes[\"']?[, ]+to save\\b"+
        "(?=$| ?[^\\p{L}\\p{N} ]| (?:[0-9]|(?:more|today|now|up to|on|big|an extra|exp|expires|ends)\\b))");
    static boolean replySave(String s){return s.contains("reply")&&REPLY_SAVE.matcher(s).find();}

    private static final Pattern SAVINGS=p(
        "\\bsave (?:up to )?[0-9]{1,3} ?%|(?:[0-9]{1,3}(?:\\.[0-9]{1,2})? ?%|[$][0-9]{1,4}(?:\\.[0-9]{1,2})?)\\s*(?:off|discount|savings?|back)\\b|"+
        "\\b(?:save (?:up to )?[$] ?[0-9]+|bogo(?:f)?|buy (?:1|one).{0,30}get (?:1|one)|"+
        "two for one|2[ -]for[ -]1|half[ -]off|half[ -]price|free (?:gift|shipping|trial)|exclusive (?:discount|offer)|promo code)\\b");
    private static final Pattern SELL=p(
        "\\b(?:(?:reply|text|send) (?:with )?[\"']?(?:y|yes|claim|deal|save|shop|join|go)[\"']? (?:to |and )?(?:save|redeem|shop|claim|get|unlock|order)|"+
        "shop (?:now|today|online|in store|the|our)|order (?:now|today)|redeem (?:now|this|at|your)|"+
        "use (?:promo |coupon |discount )?code|use [a-z0-9]{3,18} at checkout|at checkout|claim (?:now|your)|"+
        "today only|this weekend only|ends? (?:today|tonight|soon|at|in|tomorrow|sunday|monday|tuesday|wednesday|thursday|friday|saturday)|"+
        "exp(?:ires?|iration)?[. :]+(?:[0-9]+|today|tonight|tomorrow)|while supplies last|limited[ -]time|"+
        "online only|in[ -]store only|site[ -]?wide|store[ -]?wide|all (?:items|orders|styles)|your (?:entire )?(?:order|purchase)|"+
        "clearance|flash sale|black friday|cyber monday|deal of the day|exclusive savings)\\b");
    private static final Pattern BRAND=p("^[\\p{L}0-9][\\p{L}0-9&' ._-]{1,38}[:|] ");
    private static final Pattern PERSONAL=p("\\b(?:i (?:just |already )?(?:got|found|bought|paid|ordered|used|saved)|we (?:just )?(?:got|bought|used|saved)|can you|did you|should (?:we|i)|let's|do you (?:want|think)|want to come|see you there)\\b");
    private static final Pattern TRANSACTION=p("\\b(?:booking (?:reference|confirmed)|order (?:number|confirmed|placed)|thanks? for (?:registering|signing up|booking|enrolling)|registration (?:complete|confirmed|received|successful)|registered for|already enrolled|you'?re (?:booked|confirmed|registered)|your tickets?|ticket confirmation|attendance reminder|permission slip|bring (?:your|a)|drop[ -]?off|pick[ -]?up|waitlist update|schedule change|waiver required|class reminder|reminder (?:from|for|about)|has been rescheduled)\\b");
    static boolean discount(String s,boolean link){
        if(!SAVINGS.matcher(s).find()||TRANSACTION.matcher(s).find()||PERSONAL.matcher(s).find())return false;
        return SELL.matcher(s).find()||BRAND.matcher(s).find()||link;
    }

    private static final Pattern EVENT=p(
        "\\b(?:camps?|daycamp|workshops?|classes|class|events?|activities|sessions?|lessons?|"+
        "tickets?|festival|concerts?|programs?|clinics?|kids'? night|parents'? night|open play|open gym|"+
        "play sessions?|kids'? club|family fun|trampoline park|birthday parties|webinars?|summer sports|showtimes?)\\b");
    private static final Pattern ENROLL=p(
        "\\b(?:register (?:now|today|here|online|early|for)|registration (?:is )?(?:open|opens|ends|closes)|"+
        "sign[ -]?up (?:now|today|here|for|online)|enroll (?:now|today|here|online)|enrollment (?:is )?open|"+
        "(?:book|reserve|claim|secure|grab|save) (?:a |your |the )?(?:spot|seat|space|place|ticket|pass)s?|"+
        "(?:buy|get|book) (?:your )?tickets|tickets (?:are )?on sale|book (?:now|today|online)|"+
        "(?:limited|few|last|remaining) (?:spots|seats|spaces)|(?:spots|seats|spaces) (?:are )?(?:left|limited|filling|still available)|"+
        "early[ -]?bird|selling fast|last chance|join us (?:for|at))\\b");
    private static final Pattern HOOK=p(
        "\\b(?:camp is on|camps are back|school'?s out|need a break|ready (?:to|for)|fun awaits|let us entertain|"+
        "keep (?:your |the )?(?:kids|children) busy|looking for (?:something|a fun)|quiet house|holiday fun|give (?:yourself|the kids))\\b");
    static boolean activity(String s,boolean machine,boolean link){
        if(!EVENT.matcher(s).find()||TRANSACTION.matcher(s).find()||PERSONAL.matcher(s).find())return false;
        boolean brand=BRAND.matcher(s).find(),hook=HOOK.matcher(s).find();
        return (ENROLL.matcher(s).find()&&(machine||link||brand||hook))||
            (link&&hook&&(brand||machine||s.contains("camp is on")||s.contains("camps are back")));
    }

    // A time-sensitive change, actual travel document or booking remains eligible.
    // A tasting flight or pet boarding must not grant a marketing exemption.
    // Require an explicit flight identifier or a pairing with operational details.
    private static final Pattern FLIGHT_ID=p(
        "\\b(?:flight|flt\\.?)\\s*(?!of |for |at |in |on |by |is |to |or |and |was |get |buy )(?:(?:no\\.?|number|#) ?)?"+
        "(?:[a-z]{1,3}[- ]?|[0-9][a-z][- ]?|[a-z][0-9] )?[0-9]{1,4}[a-z]?\\b(?! ?[%$]|[.]\\d)");
    private static final Pattern AIR_SUBJECT=p("\\b(?:flights?|flt|airlines?|airways|airport|air travel|boarding)\\b");
    // A carrier code without the word "flight" also needs a concrete airport signal.
    private static final Pattern CODE_AT_GATE=p(
        "\\b(?:[a-z]{2}|[a-z][0-9]|[0-9][a-z])[- ]?[0-9]{1,4}[a-z]?\\b");
    private static final Pattern GATE=p("\\b(?:gate (?:[a-z]?\\d{1,3}[a-z]?|change|update|is now)|new gate|terminal [a-z0-9]{1,3})\\b");
    private static final Pattern AIR_DETAIL=p(
        "\\b(?:check[ -]?in|boarding (?:pass|time|group|zone|starts|begins|closes|ends|now|has|at \\d{1,2}|started)|"+
        "now boarding|final boarding call|baggage|takeoff|landed|landing|(?<!new )arrival|departure|"+
        "departs?|departing|arrives?|arriving|boards|on time|delayed|delays?|diverted|rebooked|"+
        "cancelled|canceled|rescheduled|itinerary|flight (?:status|update|changes?|(?:has )?changed|reminder)|"+
        "your (?:upcoming )?flight (?:to|from|leaves)|reminder (?:for|about) your flight)\\b");
    static boolean flightNotice(String s){
        boolean gate=(s.contains("gate")||s.contains("terminal"))&&GATE.matcher(s).find();
        if(gate&&CODE_AT_GATE.matcher(s).find())return true;
        if(!s.contains("flight")&&!s.contains("flt")&&!s.contains("board")&&!s.contains("air"))return false;
        return FLIGHT_ID.matcher(s).find()||(AIR_SUBJECT.matcher(s).find()&&(gate||AIR_DETAIL.matcher(s).find()));
    }
    private static final Pattern TRIP=p("\\b(?:railway|train|amtrak|bus trip|hotel|shuttle|cruise)\\b");
    private static final Pattern IMPORTANT_TRIP=p(
        "\\b(?:delay\\w*|cancell?\\w*|chang\\w*|reschedul\\w*|divert\\w*|disrupt\\w*|missed|rebook\\w*|"+
        "new (?:gate|departure|arrival|time)|gate (?:is now|update)|different gate|terminal update|moved|earlier|later than|"+
        "now boarding|boarding (?:now|has|started)|final call|urgent|last call|action required|immediately|emergency|"+
        "baggage|lost|refund\\w*|charged|payment|receipt|voucher|ticket number|e[ -]?ticket|boarding pass|"+
        "itinerary|reservation (?:confirmed|number|code)|booking (?:reference|confirmed|number)|confirmation (?:code|number)|"+
        "check[ -]?in (?:failed|problem)|unable to|revised|updated? (?:time|departure|arrival)|security|verification|fraud|appointment|clinic|doctor|prescription|school|student)\\b");
    private static final Pattern ROUTINE=p(
        "\\b(?:boarding (?:ends|closes|begins|starts) (?:approximately )?[0-9]{1,3} (?:min|mins|minutes) (?:before|prior)|"+
        "(?:check[ -]?in|online check[ -]?in) (?:for .{1,75} )?(?:is (?:now )?|now )?(?:open|available|opens)|"+
        "(?:it'?s |it is )?time to check[ -]?in|check[ -]?in (?:now|online) for|you can (?:now )?check[ -]?in|"+
        "(?:your |upcoming )?(?:flight|train|shuttle) [a-z0-9-]{1,10} (?:is (?:scheduled to |on time)|departs|arrives|will depart|will arrive)|"+
        "your (?:flight|train|shuttle) (?:is on time|leaves|departs|arrives)|check[ -]?in (?:starts|begins) at|"+
        "check[ -]?out (?:time )?is (?:at |by )?|reminder (?:for|about) your (?:flight|trip|stay))\\b");
    private static final Pattern TRIP_NOTICE=p(
        "\\b(?:we look forward to (?:seeing|welcoming)|boarding (?:ends|closes) [0-9]+ (?:mins?|minutes) (?:prior|before)|"+
        "check[ -]?in is now (?:open|available)|reminder|your upcoming (?:flight|train|hotel stay|trip)|flight status)\\b");
    static boolean trip(String s,boolean air){return air||TRIP.matcher(s).find();}
    static boolean protectedTrip(String s){return IMPORTANT_TRIP.matcher(s).find();}
    static boolean routine(String s,boolean machine,boolean link){
        return ROUTINE.matcher(s).find()&&
            (machine||link||BRAND.matcher(s).find()||TRIP_NOTICE.matcher(s).find());
    }
    private static final Pattern NOTICE=p(
        "\\b(?:do not reply|don'?t reply|no[ -]?reply|automated (?:text|message|alert|notice|reminder)|"+
        "this is (?:an? )?(?:automated )?reminder|appointment reminder|reminder from|verification code|security code|"+
        "your (?:order|delivery|reservation|appointment|payment|receipt|prescription|package|request|account|ride) (?:is|was|has|will|can|for|number|arrives|shipped)|"+
        "receipt can be found|transaction alert|fraud alert|order confirmation|tracking (?:number|link)|msg ?& ?data rates)\\b");
    static boolean automated(String sender,String normalized){
        if(normalized.isEmpty())return false;
        return (sender.length()>=3&&sender.length()<=6&&SHORT.matcher(sender).matches())||
            NOTICE.matcher(normalized).find()||FilterRules.footer(normalized)||(trip(normalized,flightNotice(normalized))&&routine(normalized,false,false));
    }
    private static final Pattern SHORT=p("[0-9]{3,6}");
}
