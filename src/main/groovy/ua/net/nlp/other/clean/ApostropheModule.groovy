package ua.net.nlp.other.clean

import org.apache.commons.lang3.RegExUtils

import groovy.transform.CompileStatic
import groovy.transform.PackageScope

@PackageScope
@CompileStatic
class ApostropheModule {
    OutputTrait out
    LtModule ltModule

    String fixWeirdApostrophes(String t01) {
        // fix weird apostrophes
        t01 = t01.replaceAll(/(?iu)([бвгґдзкмнпрстфхш])[\"\u201D\u201F\u02BE\u02CB\u0022\u2018\uA78C\u2032\u05F3\u0313\u0384\u0092\u201B\u201C\u055A\u2018\u02C8\u1FBF\u1FBD\u02B9\u1FFD\u02BB\u2017\u0060\u00B4?*]([єїюя])/, /$1'$2/) // "
        t01 = t01.replaceAll(/(?iu)[´`]([аеєиіїоуюя])/, '\u0301$1')
//        t0 = t0.replaceAll(/(?iu)([а-яіїєґ'\u2019\u02BC\u2013-]*)[´`]([а-яіїєґ'\u2019\u02BC\u2013-]+)/, { all, w1, w2
//                  def fix = "$w1'$w2"
//                knownWord(fix) ? fix : all
//        }

        return t01
    }
    
    String fixSpacedApostrophes(String t01) {
        t01 = t01.replaceAll(/([а-яїієґА-ЯІЇЄҐ]+) (['\u2019\u02BC][яєюїЯЄЮЇ][а-яіїєґА-ЯІЇЄҐ]+)/, { all, w1, w2 ->
            String fix = "${w1}${w2}"
            ltModule.knownWord(fix) ? fix : all
        })

        return t01
    }

    String fixBlankedApostrophes(String t01) {
        t01 = t01.replaceAll(/(?iu)([а-яїієґ]+[бвгґдзкмнпрстфхш]) ([яєюї][а-яіїєґ-]+)/, { all, w1, w2 ->
            // "під їдь" but "not з їжі"
            def w1tags = ltModule.getTagSet(w1)
            def w2tags = ltModule.getTagSet(w2)
            
            // force prep + verb, but skip otherwise if both words known 
            if( w1tags.contains('prep') 
                    && w2tags == ['verb'] as Set ) {
            }
            else {
                if( w1tags && w2tags ) {
                    return all
                }
            }

            String fix = "${w1}'${w2}"
            return ltModule.knownWord(fix) ? fix : all
        })

        return t01
    }
}
