package io.github.dkruempe.kb.search;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Exact technical entities named by a query.
 *
 * <p>The coverage gates ask whether enough of the question's vocabulary occurs
 * in the evidence. That is the wrong question for near misses: a user who asks
 * about {@code spring.jpa.ddl-auto} gets a passage about
 * {@code spring.jpa.hibernate.ddl-auto}, and every surrounding word matches.
 * The entity named by the question is absent, so the passage cannot answer it.
 *
 * <p>This extractor is deliberately separate from
 * {@link io.github.dkruempe.kb.index.IdentifierExtractor}: that one feeds the Lucene
 * identifier field and must stay stable for the index format, while the gate
 * only needs query-side shapes. Nothing here touches the index or a model, so
 * the strict gate costs a handful of regular expressions and substring checks
 * per request.
 */
public final class AnswerabilitySpecifics {

    /** Query-side entity shapes that must occur verbatim in the evidence. */
    public enum Kind {
        /** Dotted key or path: {@code spring.config.import}, {@code db2.jdbc.url}. */
        DOTTED,
        /** Underscored identifier: {@code DB2_PARALLEL_SCAN_LEVEL}, {@code MON_GET_LOCKS}. */
        UNDERSCORE,
        /** Assignment: {@code DISP=HOLD}, {@code sysplex=filesys}. */
        ASSIGNMENT,
        /** Upper-case command phrase: {@code EXEC CICS DELETE FILE}. */
        COMMAND,
        /** lowerCamelCase name: {@code passwordEncoder}, {@code JdbcCursorItemReader}. */
        CAMEL,
        /** Capitalised product or entity: {@code Helidon}, {@code InnoDB}. */
        PROPER,
        /** Letters followed by a code number: {@code COMP-7}, {@code SQLCODE -803}. */
        CODE,
        /** Qualified number: {@code type 512}, {@code record type 90}. */
        NUMBERED
    }

    /** One named entity and the evidence check that proves it exists. */
    public record Entity(Kind kind, String value) {
    }

    private static final Pattern DOTTED = Pattern.compile(
            "(?<![\\p{L}\\p{N}])[A-Za-z][A-Za-z0-9_-]*+(?:\\.[A-Za-z0-9_-]++)++"
                    + "(?![\\p{L}\\p{N}])");
    private static final Pattern UNDERSCORE = Pattern.compile(
            "(?<![\\p{L}\\p{N}_])_*+[A-Za-z0-9]++(?:_[A-Za-z0-9]++)++"
                    + "(?![\\p{L}\\p{N}_])");
    private static final Pattern ASSIGNMENT = Pattern.compile(
            "(?<![\\p{L}\\p{N}])[A-Za-z][A-Za-z0-9_.-]*+=[A-Za-z0-9_.-]++"
                    + "(?![\\p{L}\\p{N}])");
    private static final Pattern CODE = Pattern.compile(
            "(?<![\\p{L}\\p{N}])[A-Za-z]{2,10}-\\d{1,5}(?![\\p{L}\\p{N}])");
    private static final Pattern NUMBERED = Pattern.compile(
            "(?i)\\b(?:record\\s+type|type|code)\\s+(\\d{1,6})\\b");
    private static final Pattern CAMEL = Pattern.compile(
            "(?<![\\p{L}\\p{N}])[a-z][a-z0-9]*+[A-Z][A-Za-z0-9]*+"
                    + "(?![\\p{L}\\p{N}])");
    private static final Pattern PROPER = Pattern.compile(
            "(?<![\\p{L}\\p{N}])[A-Z][A-Za-z0-9]{2,}+(?![\\p{L}\\p{N}])");
    private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{N}_]+");

    private static final Set<String> COMMAND_OPENERS = Set.of("exec", "cemt", "ceda", "cedc");
    /**
     * Products whose name introduces a command language rather than a normal
     * noun phrase. After these the remaining upper-case run is the command.
     */
    private static final Set<String> COMMAND_ENVIRONMENTS = Set.of("tso", "jcl");
    private static final Set<String> PRODUCT_NAMES = Set.of("cobol", "jcl", "cics", "db2", "sql",
            "spring", "boot", "java", "zos", "vsam", "ims", "tso", "racf", "le", "hlasm");

    private AnswerabilitySpecifics() {
    }

    /**
     * Extract the entities a query names. Duplicates are removed so the gate
     * does not check the same key twice.
     */
    public static List<Entity> extract(String query, boolean german) {
        if (query == null || query.isBlank()) {
            return List.of();
        }
        LinkedHashSet<Entity> entities = new LinkedHashSet<>();
        List<int[]> claimed = new ArrayList<>();

        addMatches(entities, claimed, DOTTED, query, Kind.DOTTED, true);
        addMatches(entities, claimed, UNDERSCORE, query, Kind.UNDERSCORE, true);
        addMatches(entities, claimed, ASSIGNMENT, query, Kind.ASSIGNMENT, false);
        addMatches(entities, claimed, CODE, query, Kind.CODE, true);

        Matcher numbered = NUMBERED.matcher(query);
        while (numbered.find()) {
            String qualifier = numbered.group().toLowerCase(Locale.ROOT)
                    .replaceAll("\\s+", " ");
            entities.add(new Entity(Kind.NUMBERED, qualifier));
            claimed.add(new int[] {numbered.start(), numbered.end()});
        }

        // A dotted key may contain a camelCase part. Requiring both would reject
        // a valid key written in kebab-case in the passage, so skip the inner
        // token; the whole key is already the stronger check.
        addMatches(entities, claimed, CAMEL, query, Kind.CAMEL, true);
        if (!german) {
            addMatches(entities, claimed, PROPER, query, Kind.PROPER, true);
        }
        // Single acronyms are not required here. A token that is absent from
        // the whole corpus is already caught by the vocabulary check, and a
        // token that exists elsewhere but not in the head is often a valid
        // answer reached through a synonym ("CECI" vs "command-level
        // interpreter"). Requiring every acronym lost real questions without
        // removing a verified near miss that the other rules did not catch.
        addCommandPhrases(entities, query);
        return List.copyOf(entities);
    }

    /**
     * True when every entity occurs in the top hit or the five-chunk window.
     * An empty entity list is vacuously true: prose questions have no exact
     * technical requirement and stay on the coverage gate.
     */
    public static boolean present(List<Entity> entities, String top1, String window) {
        if (entities == null || entities.isEmpty()) {
            return true;
        }
        String top = top1 == null ? "" : top1.toLowerCase(Locale.ROOT);
        String win = window == null ? "" : window.toLowerCase(Locale.ROOT);
        for (Entity entity : entities) {
            if (!present(entity, top, win)) {
                return false;
            }
        }
        return true;
    }

    private static boolean present(Entity entity, String top, String win) {
        String value = entity.value().toLowerCase(Locale.ROOT);
        return switch (entity.kind()) {
            case COMMAND -> commandPresent(value, top, win);
            case DOTTED -> containsDotted(top, value) || containsDotted(win, value);
            default -> containsBounded(top, value) || containsBounded(win, value);
        };
    }

    /**
     * Commands may be answered by a heading or sentence that names the verb and
     * its option without repeating the {@code EXEC CICS} prefix: the CICS
     * documentation has a "RETURN IMMEDIATE" heading and prose about "the
     * immediate option on the RETURN command". The full phrase is still the
     * primary check; the suffix after the command environment is the fallback,
     * so an invented {@code EXEC CICS DELETE FILE} is only accepted when
     * "delete file" itself occurs.
     */
    private static boolean commandPresent(String value, String top, String win) {
        if (containsPhrase(top, value) || containsPhrase(win, value)) {
            return true;
        }
        List<String> tokens = List.of(value.split(" "));
        int drop = 0;
        if (tokens.size() > 2 && "exec".equals(tokens.get(0))) {
            drop = "cics".equals(tokens.get(1)) ? 2 : 1;
        } else if (tokens.size() > 1 && COMMAND_ENVIRONMENTS.contains(tokens.get(0))) {
            drop = 1;
        }
        if (tokens.size() - drop < 2) {
            return false;
        }
        String suffix = String.join(" ", tokens.subList(drop, tokens.size()));
        return containsPhrase(top, suffix) || containsPhrase(win, suffix);
    }

    private static void addMatches(Set<Entity> entities, List<int[]> claimed, Pattern pattern,
            String query, Kind kind, boolean skipClaimed) {
        Matcher matcher = pattern.matcher(query);
        while (matcher.find()) {
            if (skipClaimed && overlaps(claimed, matcher.start(), matcher.end())) {
                continue;
            }
            String value = matcher.group().strip();
            if (value.isEmpty() || isOnlyStopwordOrShort(value)) {
                continue;
            }
            if (kind == Kind.PROPER && (isFirstWord(query, matcher.start())
                    || value.equals(value.toUpperCase(Locale.ROOT)))) {
                // Acronyms (SQLCODE, CECI) are not proper nouns and may be
                // rendered only in a heading or catalog row.
                continue;
            }
            entities.add(new Entity(kind, value));
            claimed.add(new int[] {matcher.start(), matcher.end()});
        }
    }

    private static boolean overlaps(List<int[]> claimed, int start, int end) {
        for (int[] range : claimed) {
            if (start < range[1] && end > range[0]) {
                return true;
            }
        }
        return false;
    }

    private static boolean isFirstWord(String query, int start) {
        return query.substring(0, start).isBlank();
    }

    private static boolean isOnlyStopwordOrShort(String value) {
        String lower = value.toLowerCase(Locale.ROOT);
        return lower.length() < 2 || Answerability.isStopword(lower);
    }

    /**
     * Maximal run of at least two consecutive all-caps words. A leading product
     * name that names a command environment is removed first, so
     * {@code TSO RECOVER DATASET} checks {@code RECOVER DATASET}. A product such
     * as {@code COBOL} stays part of the phrase because COBOL keywords are not
     * commands and their passages do not have to be contiguous.
     */
    private static void addCommandPhrases(Set<Entity> entities, String query) {
        List<String> current = new ArrayList<>();
        List<List<String>> runs = new ArrayList<>();
        Matcher words = WORD.matcher(query);
        int last = -1;
        while (words.find()) {
            String raw = words.group();
            boolean adjacent = last < 0 || query.substring(last, words.start()).isBlank();
            boolean caps = raw.length() >= 2
                    && raw.equals(raw.toUpperCase(Locale.ROOT))
                    && raw.chars().anyMatch(Character::isLetter);
            if (caps && (adjacent || current.isEmpty())) {
                current.add(raw.toLowerCase(Locale.ROOT));
            } else {
                if (current.size() >= 2) {
                    runs.add(List.copyOf(current));
                }
                current.clear();
                if (caps) {
                    current.add(raw.toLowerCase(Locale.ROOT));
                }
            }
            last = words.end();
        }
        if (current.size() >= 2) {
            runs.add(List.copyOf(current));
        }
        for (List<String> run : runs) {
            List<String> phrase = new ArrayList<>(run);
            if (phrase.size() > 2 && COMMAND_ENVIRONMENTS.contains(phrase.get(0))) {
                phrase.remove(0);
            }
            boolean hasProductName = phrase.stream().anyMatch(PRODUCT_NAMES::contains);
            boolean commandShaped = COMMAND_OPENERS.contains(phrase.get(0)) || !hasProductName;
            if (phrase.size() >= 2 && commandShaped) {
                entities.add(new Entity(Kind.COMMAND, String.join(" ", phrase)));
            }
        }
    }

    /** Whole-word phrase check; {@code replace keep} must not match {@code replace keepd}. */
    private static boolean containsPhrase(String lowerText, String lowerPhrase) {
        return (" " + normalize(lowerText) + " ").contains(" " + normalize(lowerPhrase) + " ");
    }

    private static String normalize(String text) {
        StringBuilder out = new StringBuilder(text.length());
        boolean space = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (Character.isLetterOrDigit(c)) {
                out.append(Character.toLowerCase(c));
                space = false;
            } else if (!space) {
                out.append(' ');
                space = true;
            }
        }
        return out.toString().strip();
    }

    /**
     * Exact occurrence with an identifier boundary. This keeps
     * {@code includeAll} from being satisfied by {@code include} and
     * {@code ddl-auto} from being satisfied by {@code ddl-automation}.
     */
    private static boolean containsBounded(String text, String value) {
        int from = 0;
        while (true) {
            int at = text.indexOf(value, from);
            if (at < 0) {
                return false;
            }
            int before = at - 1;
            int after = at + value.length();
            boolean left = before < 0 || !isIdentifierChar(text.charAt(before));
            boolean right = after >= text.length() || !isIdentifierChar(text.charAt(after));
            if (left && right) {
                return true;
            }
            from = at + 1;
        }
    }

    private static boolean isIdentifierChar(char c) {
        return Character.isLetterOrDigit(c) || c == '_' || c == '.' || c == '-';
    }

    /**
     * Dotted keys may be prefixes of a documented child key:
     * {@code logging.group} is present when the passage spells
     * {@code logging.group.web}. The left boundary still rejects a longer
     * prefix, so {@code jpa.ddl-auto} does not match inside
     * {@code spring.jpa.ddl-auto}.
     */
    private static boolean containsDotted(String text, String value) {
        int from = 0;
        while (true) {
            int at = text.indexOf(value, from);
            if (at < 0) {
                return false;
            }
            int before = at - 1;
            int after = at + value.length();
            boolean left = before < 0 || !isIdentifierChar(text.charAt(before));
            boolean right = after >= text.length() || !isKeyContinuation(text.charAt(after));
            if (left && right) {
                return true;
            }
            from = at + 1;
        }
    }

    private static boolean isKeyContinuation(char c) {
        return Character.isLetterOrDigit(c) || c == '_' || c == '-';
    }
}
