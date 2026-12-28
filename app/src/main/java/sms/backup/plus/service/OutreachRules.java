// SMS Backup+ Private 3.3, Apache-2.0. Local, stateless checks on normalized text.
package sms.backup.plus.service;

import java.util.regex.Pattern;

/**
 * Incoming text-only pitches can arrive from ordinary phone numbers without an
 * opt-out line or a URL. Require independent signs of both context and intent.
 */
final class OutreachRules {
    private OutreachRules(){}
    private static final Pattern RETURN=Pattern.compile(
        "\\b(?:we (?:really )?miss(?:ed)? (?:you|ya|u)|we(?:'ve| have) missed (?:you|ya|u)|"+
        "we(?:'d| would) love to (?:see|have) you back|we want you back|welcome back|"+
        "come (?:on )?back|we haven'?t seen you|it'?s been (?:a while|too long)|"+
        "(?:your|ur) next (?:visit|order|purchase|booking|trip in)|returning customers?|win[ -]?back)\\b");
    private static final Pattern INCENTIVE=Pattern.compile(
        "\\b(?:bogo(?:f)?|buy (?:one|1).{0,20}get (?:one|1)|two for one|2[ -]for[ -]1|"+
        "free (?:gift|drink|dessert|meal|item|shipping|upgrade|trial)|special (?:deal|offer)|"+
        "discount(?:ed)?|coupon|promo code|redeem (?:your|this)|exclusive (?:savings|offer|deal)|"+
        "save (?:up to )?[$]?[0-9]+|get [$][0-9]+|(?:reply|text|send) (?:with )?[\"']?(?:y|yes|save|deal|claim)[\"']?"+
        " (?:to |and )(?:save|unlock|claim|redeem|get|receive))\\b|"+
        "(?:[0-9]{1,3} ?%|[$][0-9]{1,4}(?:\\.[0-9]{1,2})?) ?(?:off|back|discount|credit)\\b");
    static boolean returnOffer(String s){
        return RETURN.matcher(s).find()&&INCENTIVE.matcher(s).find();
    }

    // Preserve transaction details and logistics even when they mention an offer.
    private static final Pattern ACTIVE=Pattern.compile(
        "\\b(?:earnest money|under contract|inspection|appraisal|counter[ -]?offer|closing (?:date|disclosure|documents)|"+
        "offer (?:was |has been )?(?:accepted|rejected|submitted)|signed contract|purchase agreement|"+
        "(?:showing|tour|walkthrough|walk-through) (?:is |has been )?(?:booked|scheduled|confirmed|rescheduled)|"+
        "(?:confirmed|scheduled) (?:a |the |your )?(?:tour|showing)|access code|lockbox|escrow)\\b");
    private static final Pattern HUNT=Pattern.compile(
        "\\b(?:(?:home|house|property|condo|real[ -]?estate)[ -](?:search|hunt|hunting|buying|shopping|listings?|goals?)|"+
        "(?:buy|buying|purchasing|find|looking for) (?:your |a |an )?(?:new |next |first |dream )?(?:house|home|condo|property))\\b");
    private static final Pattern QUESTION=Pattern.compile(
        "\\b(?:what would make|are you (?:still |currently )?(?:looking|interested|planning|considering)|"+
        "what (?:are|is|does) your|what'?s your|would you (?:like|be interested)|"+
        "still (?:searching|interested|looking|planning)|can i (?:send|help)|just (?:checking|following) in)\\b");
    private static final Pattern BUDGET=Pattern.compile(
        "\\b(?:price (?:range|point|target)|budget|pre[ -]?approved|monthly payment|financing)\\b");
    private static final Pattern PLACE=Pattern.compile(
        "\\b(?:neighbou?rhoods?|zip codes?|preferred (?:areas?|locations?)|specific areas?|areas? of interest|bedrooms?)\\b");
    private static final Pattern WHEN=Pattern.compile(
        "\\b(?:timeline|time[ -]?frame|move[ -]?(?:in |out )?date|how soon|when (?:are|do|would) you)\\b");
    private static final Pattern BROKER=Pattern.compile(
        "\\b(?:realtor|brokerage|realty|real estate agent|listing alerts?|send you listings|new listings|" +
        "homes? (?:for sale|on the market)|set up (?:a |your )?search)\\b");
    private static final Pattern PROPERTY=Pattern.compile(
        "\\b(?:homes?|houses?|property|properties|condos?|real[ -]?estate|your land|your lot|vacant lot|parcel of land)\\b");
    private static final Pattern SELL=Pattern.compile(
        "\\b(?:we buy (?:homes|houses|properties)|(?:selling|sell|buy|buying|purchase|purchasing) "+
        "(?:your|the|this|a) (?:house|home|property|lot|land|place)|interested in selling|open to selling|"+
        "consider selling|(?:offer|price) (?:for|on) your (?:home|house|land|property)|"+
        "sell (?:it|for cash)|looking to sell)\\b");
    private static final Pattern CASH=Pattern.compile(
        "\\b(?:(?:all[ -]?)?cash (?:buyer|offer|price|deal)|offer (?:you )?cash|for cash|"+
        "no (?:agent |realtor )?(?:fees|repairs|commissions?)|as[ -]?is|close (?:quickly|fast|in [0-9]+ days)|"+
        "cover (?:all |your )?closing costs|local (?:real estate )?investor|fair offer)\\b");
    static boolean realEstate(String s){
        if(!(s.contains("home")||s.contains("house")||s.contains("propert")||s.contains("condo")||
             s.contains("estate")||s.contains("selling")||s.contains("land")||s.contains("lot")||s.contains("place")))return false;
        if(ACTIVE.matcher(s).find())return false;
        if(PROPERTY.matcher(s).find()&&SELL.matcher(s).find()&&CASH.matcher(s).find())return true;
        if(!HUNT.matcher(s).find()||!QUESTION.matcher(s).find())return false;
        int signals=(BUDGET.matcher(s).find()?1:0)+(PLACE.matcher(s).find()?1:0)+(WHEN.matcher(s).find()?1:0);
        return signals>=2||BROKER.matcher(s).find()&&(signals>0||s.contains("listings"));
    }
}
