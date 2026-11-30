package ua.net.nlp.tools.tag

import java.util.regex.Pattern

import org.languagetool.AnalyzedSentence
import org.languagetool.AnalyzedToken
import org.languagetool.AnalyzedTokenReadings
import org.languagetool.JLanguageTool
import org.languagetool.tagging.ru.RussianTagger

import ua.net.nlp.tools.tag.TagTextCore
import ua.net.nlp.tools.tag.TagTextCore.TaggedSentence
import ua.net.nlp.tools.tag.TagTextCore.TaggedToken
import ua.net.nlp.tools.tag.TagOptions

import groovy.transform.CompileStatic
import groovy.transform.PackageScope


@PackageScope
@CompileStatic
class TagStats {
    static final Pattern CYR_LETTER = Pattern.compile(/[а-яіїєґА-ЯІЇЄҐ]/)
    static final Pattern ONLY_CYR_LETTER = Pattern.compile(/[а-яіїєґА-ЯІЇЄҐ'-]+/)
    static final Pattern IGNORE_TAGS_FOR_LEMMA = Pattern.compile(/arch|alt|short|long|bad/)
//    static final Pattern NON_UK_LETTER = Pattern.compile(/[ыэъёЫЭЪЁ]|ие|ИЕ|ннн|оі$|[а-яіїєґА-ЯІЇЄҐ]'?[a-zA-Z]|[a-zA-Z][а-яіїєґА-ЯІЇЄҐ]/)

    TagOptions options
    
    Map<String, Integer> homonymFreqMap = [:].withDefault { 0 }
    Map<String, Set<String>> homonymTokenMap = [:].withDefault{ new LinkedHashSet<>() }
    Map<String, Integer> unknownMap = [:].withDefault { 0 }
    Map<String, Integer> unclassMap = [:].withDefault { 0 }
    Map<String, Integer> frequencyMap = [:].withDefault { 0 }
    Map<String, Integer> lemmaFrequencyMap = [:].withDefault { 0 }
    Map<String, Set<String>> lemmaFrequencyPostagsMap = [:].withDefault { [] as Set }
    Set lemmaAmbigs = new HashSet<>()
    Map<String, Integer> knownMap = [:].withDefault { 0 }
    int knownCnt = 0
    // filename -> unknown/unclass pct
    Map<String, List<Integer>> unknownPctMap = [:]
    @Lazy
    RussianTagger ruTagger = { RussianTagger.INSTANCE }()

    public Map<String, Integer> disambigMap = [:].withDefault { 0 }
    
    synchronized void add(TagStats stats) {
        stats.homonymFreqMap.each { k,v -> add(homonymFreqMap, k, v) }
        stats.homonymTokenMap.each { k,v -> homonymTokenMap[k].addAll(v) }
        stats.unknownMap.each { k,v -> add(unknownMap, k, v) }
        stats.unclassMap.each { k,v -> add(unclassMap, k, v) }
        stats.knownMap.each { k,v -> add(knownMap, k, v) }
        stats.frequencyMap.each { k,v -> add(frequencyMap, k, v) }
        stats.lemmaFrequencyMap.each { k,v -> add(lemmaFrequencyMap, k, v) }
        stats.lemmaFrequencyPostagsMap.each { k,v -> lemmaFrequencyPostagsMap[k].addAll(v) }
        lemmaAmbigs.addAll(stats.lemmaAmbigs)
        knownCnt += stats.knownCnt
        
        stats.disambigMap.each { k,v -> add(disambigMap, k, v) }
    }

    static <K> void add(Map<K,Integer> map, K key, Integer value) {
        map.put(key, map.get(key) + value)
    }
    
    @CompileStatic
    def collectUnknown(List<TaggedSentence> analyzedSentences) {
        for (TaggedSentence sent: analyzedSentences) {
            sent.tokens?.each { TTR ttr ->
                TaggedToken tk = ttr.tokens[0]
                if( tk.tags == 'unknown' ) {
                    if( goodForStats(tk.value) ) {
                        add(unknownMap, tk.value, 1)
                    }
                }
                else if( tk.tags == 'unclass' ) {
                    try { 
                        add(unclassMap, tk.value, 1)
                    }
                    catch (Exception e) {
                        System.err.println("Failed on token: $tk\nSent: ${sent.tokens}")
                        throw e
                    }
                }
                else if( tk.value =~ CYR_LETTER ) {
                    knownCnt++
                    add(knownMap, tk.value, 1)
                }
            }
        }
    }

    boolean goodForStats(String word) {
        ! options.filterUnknown || ! knownWordRu(word)
    }
    
    private static final RU_LETTERS = ~/[а-яё]/
    
    boolean knownWordRu(String word) {
        if( ! (word.toLowerCase() =~ RU_LETTERS ) )
            return false 

        try {
            return ! ruTagger.tag(Arrays.asList(word))[0][0].hasNoTag()
        }
        catch (Exception e) {
            System.err.println("Failed on word: $word")
            throw e
        }
    }


    @CompileStatic
    def collectHomonyms(List<AnalyzedSentence> analyzedSentences) {

        for (AnalyzedSentence analyzedSentence : analyzedSentences) {
            for(AnalyzedTokenReadings readings: analyzedSentence.getTokens()) {
                if( readings.getReadingsLength() < 2 )
                    continue

                List<AnalyzedToken> tokenReadings = new ArrayList<>(readings.getReadings())
                tokenReadings.removeIf{ AnalyzedToken it -> 
                    it.getPOSTag() == null \
                        || it.getPOSTag() in [JLanguageTool.SENTENCE_END_TAGNAME, JLanguageTool.PARAGRAPH_END_TAGNAME] \
                        || it.getPOSTag().startsWith('<') 
                }

                if( tokenReadings.size() < 2 )
                    continue

                def key = tokenReadings.join("|")
                add(homonymFreqMap, key, 1)
                homonymTokenMap[key] << readings.getCleanToken()
            }
        }
    }


    @CompileStatic
    def collectFrequency(List<AnalyzedSentence> analyzedSentences) {
        for (AnalyzedSentence analyzedSentence : analyzedSentences) {
            analyzedSentence.getTokensWithoutWhitespace()[1..-1].each { AnalyzedTokenReadings tokenReadings ->
                if( ! TagTextCore.isTagEmpty(tokenReadings.getAnalyzedToken(0).getPOSTag())
                        && ! "unclass".equals(tokenReadings.getAnalyzedToken(0).getPOSTag())
                        && tokenReadings.getToken() =~ CYR_LETTER ) {
//                            && ! (tokenReadings.getToken() =~ /[ыэъё]|[а-яіїєґА-ЯІЇЄҐ]'?[a-zA-Z]|[a-zA-Z][а-яіїєґА-ЯІЇЄҐ]/) ) {
                    def tkn = tokenReadings.getCleanToken()
                    if( tokenReadings.getReadings().find{ it.lemma =~ /^[А-ЯІЇЄҐ]/ } == null ) {
                      tkn = tkn.toLowerCase()
                    }
                    add(frequencyMap, tkn, 1)
                }
            }
        }
    }

    @CompileStatic
    def collectLemmaFrequency(List<AnalyzedSentence> analyzedSentences) { 
        for (AnalyzedSentence analyzedSentence : analyzedSentences) {
            analyzedSentence.getTokensWithoutWhitespace()[1..-1].each { AnalyzedTokenReadings tokenReadings ->
                 Map<String, List<AnalyzedToken>> lemmas = tokenReadings.getReadings()
                    .findAll { it.getLemma() \
                        && tokenReadings.getCleanToken() ==~ ONLY_CYR_LETTER \
                        && ! (it.getPOSTag() =~ /unknown|unclass|symb/ ) //IGNORE_TAGS_FOR_LEMMA) 
                    }
                    .groupBy{ it.getLemma() }
                
                lemmas.each { String k, List<AnalyzedToken> v ->
                    add(lemmaFrequencyMap, k, 1)
                    if( lemmas.size() > 1 ) {
                        lemmaAmbigs << k
                    }
                    def tags = v.findAll { 
                        it.getPOSTag() && ! it.getPOSTag().startsWith("SENT") 
                    }.collect { 
                        it.getPOSTag().replaceFirst(/:.*/, '') 
                    }
                    lemmaFrequencyPostagsMap[k].addAll( tags ) 
                }
            }
        }
    }


    def printHomonymStats() {

        def printStream
        if( options.output == "-" ) {
            printStream = System.out
            printStream.println "\n\n"
        }
        else {
            def outputFile = new File(getStatFilename('homonym'))
            printStream = new PrintStream(outputFile, "UTF-8")
        }

        printStream.println("Час-та\tОм.\tЛем\tСлово\tОмоніми")

        homonymFreqMap
            .sort { -it.value }
            .each{ k, v ->
                def items = k.split(/\|/)
                def homonimCount = items.size()
                def posHomonimCount = items.collect { it.split(":", 2)[0] }.unique().size()
    
                def lemmasHaveCaps = items.any { Character.isUpperCase(it.charAt(0)) }
                if( ! lemmasHaveCaps ) {
                    homonymTokenMap[k] = homonymTokenMap[k].collect { it.toLowerCase() } as Set
                }
    
                def str = String.format("%6d\t%d\t%d\t%s\t\t%s", v, homonimCount, posHomonimCount, homonymTokenMap[k].join(","), k)
                printStream.println(str)
            }
    }

    String getStatFilename(String suffix) {
        def name = "all.tagged"
//        if( options.output && options.output != "-" ) {
//            name = options.output.replaceFirst(/\.(txt|xml|json)$/, '')
//        }
//        else if( options.isSingleFile() ) {
//            name = options.inputFiles[0].replaceFirst(/\.(txt|xml|json)$/, '')
//        }
        name += ".${suffix}.txt"
    }

    def printUnknownStats() {
        def printStream
        if( options.output == "-" ) {
            printStream = System.out
            printStream.println "\n\nUnknown:\n\n"
        }
        else {
            def outputFile = new File(getStatFilename('unknown'))
            printStream = new PrintStream(outputFile, "UTF-8")
        }

        unknownMap
            .sort { it.key }
            .each{ k, v ->
                def str = String.format("%6d\t%s", v, k)
                printStream.println(str)
            }

        int unknownCnt = unknownMap ? unknownMap.values().sum() as int : 0
        double unknownPct = knownCnt+unknownCnt ? (double)unknownCnt*100/(knownCnt+unknownCnt) : 0
        println "Known: $knownCnt, unknown: $unknownCnt, " + String.format("%.1f", unknownPct) + "%"

        double unknownUniquePct = knownMap.size()+unknownMap.size() ? (double)unknownMap.size()*100/(knownMap.size()+unknownMap.size()) : 0
        println "Known unique: ${knownMap.size()}, unknown unique: " + unknownMap.size() + ", " + String.format("%.1f", unknownUniquePct) + "%"

        Map unknownWordsMap = unknownMap.findAll { k,v -> k =~ /(?iu)^[а-яіїєґ][а-яіїєґ'-]*/ }
        double unknownUniqueWordPct = knownMap.size()+unknownWordsMap.size() ? (double)unknownWordsMap.size()*100/(knownMap.size()+unknownWordsMap.size()) : 0
        println "\tunknown unique (letters only): " + unknownWordsMap.size() + ", " + String.format("%.1f", unknownUniqueWordPct) + "%"

        printUnclassStats()

        if( unknownPctMap ) {
            def outputFile = new File(getStatFilename('unknownPcts'))
            outputFile.text = ''
            unknownPctMap
                .sort { -it.value[0] }
                .each { k, v ->
                    def str = String.format("%s\t%.1f (%d lines)\n", k, ((float)v[0])/10.0, v[1])
                    outputFile << str
                }
        }

    }

    def printUnclassStats() {
        def printStream
        if( options.output == "-" ) {
            printStream = System.out
            printStream.println "\n\nUnclass:\n\n"
        }
        else {
            def outputFile = new File(getStatFilename('unclass'))
            printStream = new PrintStream(outputFile, "UTF-8")
        }

        unclassMap
            .sort { it.key }
            .each{ k, v ->
                def str = String.format("%6d\t%s", v, k)
                printStream.println(str)
            }
    }
    
    def printFrequencyStats() {

        def printStream
        if( options.output == "-" ) {
            printStream = System.out
            printStream.println "\n\n"
        }
        else {
            def outputFile = new File(getStatFilename('freq'))
            printStream = new PrintStream(outputFile, "UTF-8")
        }

        frequencyMap
        .sort { it.key }
        .each{ k, v ->
            def str = String.format("%6d\t%s", v, k)
            printStream.println(str)
        }
    }

    def printLemmaFrequencyStats() {

        println "Unique lemmas: ${lemmaFrequencyMap.size()}"

        def printStream
        if( options.output == "-" ) {
            printStream = System.out
            printStream.println "\n\n"
        }
        else {
            def outputFile = new File(getStatFilename('lemma.freq'))
            printStream = new PrintStream(outputFile, "UTF-8")
        }

        lemmaFrequencyMap
            .sort { it.key }
            .each{ k, v ->
                String amb = k in lemmaAmbigs ? "\tA" : ""
                def str = String.format("%6d\t%s%s\t%s", v, k, amb, lemmaFrequencyPostagsMap[k].join(","))
                printStream.println(str)
            }
    }
}
