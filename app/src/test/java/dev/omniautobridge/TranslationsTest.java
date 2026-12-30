package dev.omniautobridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** Every translation must declare exactly the same string and plural names as English. */
public class TranslationsTest {
    private static final File RES = new File("src/main/res");
    private static final Pattern NAME = Pattern.compile("<(?:string|plurals) name=\"([^\"]+)\"");

    @Test
    public void everyLocaleHasTheSameKeysAsEnglish() throws Exception {
        Set<String> english = translatableNames(new File(RES, "values/strings.xml"));
        assertFalse("English strings not found", english.isEmpty());

        List<File> locales = localeStringFiles();
        assertTrue("no translations found", locales.size() >= 10);

        for (File file : locales) {
            assertEquals("key mismatch in " + file.getParentFile().getName(),
                    english, names(file));
        }
    }

    @Test
    public void everyDeclaredLocaleIsListedInLocaleConfig() throws Exception {
        String config = read(new File(RES, "xml/locales_config.xml"));
        for (File file : localeStringFiles()) {
            String code = file.getParentFile().getName().substring("values-".length());
            assertTrue(code + " missing from locales_config.xml",
                    config.contains("android:name=\"" + code + "\""));
        }
    }

    /** Without its placeholder, a hint would no longer say which buttons can be spoken. */
    @Test
    public void everyTranslationKeepsThePlaceholdersOfTheEnglishText() throws Exception {
        Map<String, List<String>> english = placeholders(new File(RES, "values/strings.xml"));
        for (File file : localeStringFiles()) {
            placeholders(file).forEach((name, found) -> assertEquals(
                    name + " in " + file.getParentFile().getName(), english.get(name), found));
        }
    }

    private static Map<String, List<String>> placeholders(File file) throws Exception {
        Map<String, List<String>> byName = new TreeMap<>();
        Matcher string = Pattern.compile("<string name=\"([^\"]+)\"[^>]*>(.*?)</string>")
                .matcher(read(file));
        while (string.find()) {
            byName.put(string.group(1), Pattern.compile("%\\d+\\$[a-z]").matcher(string.group(2))
                    .results().map(MatchResult::group).sorted().collect(Collectors.toList()));
        }
        return byName;
    }

    private static List<File> localeStringFiles() {
        List<File> files = new ArrayList<>();
        for (File dir : RES.listFiles()) {
            if (dir.getName().startsWith("values-")
                    && new File(dir, "strings.xml").exists()) {
                files.add(new File(dir, "strings.xml"));
            }
        }
        return files;
    }

    private static String read(File file) throws Exception {
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    /** Names declared for translation: strings marked translatable="false" are excluded. */
    private static Set<String> translatableNames(File file) throws Exception {
        Set<String> names = names(file);
        Matcher fixed = Pattern.compile(
                "<string name=\"([^\"]+)\"[^>]*translatable=\"false\"").matcher(read(file));
        while (fixed.find()) {
            names.remove(fixed.group(1));
        }
        return names;
    }

    private static Set<String> names(File file) throws Exception {
        Set<String> names = new TreeSet<>();
        Matcher matcher = NAME.matcher(read(file));
        while (matcher.find()) {
            names.add(matcher.group(1));
        }
        return names;
    }
}
