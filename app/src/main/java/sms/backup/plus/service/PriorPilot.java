// SMS Backup+ Private 3. Keep the ten confirmed v2 writes suppressed, including after
// the owner trashes them. The digests are of independent opaque backup keys only.
// They contain no email address, phone number, message, date or Gmail credential.
package sms.backup.plus.service;

import java.util.*;

final class PriorPilot {
    private PriorPilot(){}
    static final Set<String> keys=Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
        "201681dec8e7a4ad85b74cc8ffd290f015ae485f49bb8a9920bb63f933b2d24e",
        "ab3fa976a4ac090e216074a03f4638e51b7e1c865a8f1fc3257474e29cf9a73a",
        "522cf739c937691e3747de87bdbdfa839988c693449865de59804f3d00f71e3a",
        "f85b6247ce844acfabc60f8a22f9b177a34f7768a5f77901eb5bdefef7197d2e",
        "95d6b00cfd27b2520ece2f7e2e93742303447ae81f3881265f59280b66a885f6",
        "ee173864bd17ef4a8444b8db866407415f0381d9adde3a62ad5719b435dec0c0",
        "de9a0bdd5716297a06629a1fca832c2e744f7deb4c240eb6396c341358b0f5cf",
        "4a31e5059f322f2dc9f695ef7e9f022fd21d234e551e20ccda09c51995ce5a67",
        "954f364018ff32bcf02faaf5ea31207fe2d3787a01a46de2e7ab2a4a329ba11f",
        "61b4be30100a6548fb20bef5b3ac0355ff20a914eb150bbf961b5ec8df24912d"
    )));
    static boolean seen(Match.Stamp s){
        return "SMS".equals(s.kind)&&!s.key.isEmpty()&&keys.contains(Match.sha("prior-verified:"+s.key));
    }
}
