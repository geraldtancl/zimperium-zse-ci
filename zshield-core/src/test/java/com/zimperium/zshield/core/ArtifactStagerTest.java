package com.zimperium.zshield.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class ArtifactStagerTest {
    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    @Test
    public void testA1_androidApkAndAabStagingPreservesLayout() throws Exception {
        Path protectedDir = temp.newFolder("android-protected").toPath();
        Path outputDir = temp.newFolder("android-staged").toPath();
        write(protectedDir.resolve("release/app-protected.apk"), "apk-bytes");
        write(protectedDir.resolve("bundle/app-protected.AAB"), "aab-bytes");
        write(protectedDir.resolve("mapping/mapping.txt"), "mapping");

        List<Path> staged = ArtifactStager.stageAndroid(protectedDir, outputDir);

        assertEquals(2, staged.size());
        assertTrue(Files.isRegularFile(outputDir.resolve("release/app-protected.apk")));
        assertTrue(Files.isRegularFile(outputDir.resolve("bundle/app-protected.AAB")));
        assertFalse(Files.exists(outputDir.resolve("mapping/mapping.txt")));
    }

    @Test
    public void testA2_xcarchiveZipDittoOnMacPreservesSymlink() throws Exception {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ENGLISH);
        Assume.assumeTrue("ditto test runs only on macOS", os.contains("mac"));

        Path protectedRoot = temp.newFolder("ios-mac-protected").toPath();
        Path outputDir = temp.newFolder("ios-mac-staged").toPath();
        Path archive = protectedRoot.resolve("products/App.xcarchive");
        write(archive.resolve("Info.plist"), "plist");
        Path versionsA = archive.resolve("Products/Applications/App.app/Frameworks/Foo.framework/Versions/A/Foo");
        write(versionsA, "framework-binary");
        Path currentLink = archive.resolve("Products/Applications/App.app/Frameworks/Foo.framework/Versions/Current");
        Files.createSymbolicLink(currentLink, Paths.get("A"));

        ArtifactStager.stageIos(protectedRoot, outputDir, new XcarchiveZipper("Mac OS X"));

        Path zip = outputDir.resolve("products/App.xcarchive.zip");
        assertTrue(Files.isRegularFile(zip));

        Path extracted = temp.newFolder("ditto-extracted").toPath();
        Process proc = new ProcessBuilder("/usr/bin/ditto", "-x", "-k", zip.toString(), extracted.toString())
                .redirectErrorStream(true)
                .start();
        assertEquals(0, proc.waitFor());

        Path extractedLink = extracted.resolve(
                "App.xcarchive/Products/Applications/App.app/Frameworks/Foo.framework/Versions/Current");
        assertTrue("Expected symlink to be preserved by ditto", Files.isSymbolicLink(extractedLink));
        assertEquals(Paths.get("A"), Files.readSymbolicLink(extractedLink));
    }

    @Test
    public void testA2_xcarchiveZipJavaFallbackDoesNotFollowSymlinks() throws Exception {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ENGLISH);
        Assume.assumeFalse("Skipping symlink creation test on Windows", os.contains("win"));

        Path outsideDir = temp.newFolder("outside-target").toPath();
        write(outsideDir.resolve("secret-outside.txt"), "should-not-be-traversed");

        Path protectedRoot = temp.newFolder("ios-fallback-protected").toPath();
        Path outputDir = temp.newFolder("ios-fallback-staged").toPath();
        Path archive = protectedRoot.resolve("App.xcarchive");
        write(archive.resolve("Info.plist"), "plist");
        Files.createSymbolicLink(archive.resolve("LinkedDir"), outsideDir);

        ArtifactStager.stageIos(protectedRoot, outputDir, new XcarchiveZipper("Linux"));

        Path zip = outputDir.resolve("App.xcarchive.zip");
        assertTrue(Files.isRegularFile(zip));

        Set<String> entries = zipEntries(zip);
        assertTrue(entries.contains("App.xcarchive/Info.plist"));
        assertTrue(entries.contains("App.xcarchive/LinkedDir"));
        assertFalse("Fallback zipper must not follow directory symlinks",
                entries.contains("App.xcarchive/LinkedDir/secret-outside.txt"));
    }

    @Test
    public void testA3_iosIpaCopiedAndNestedIpaInXcarchiveExcluded() throws Exception {
        Path protectedRoot = temp.newFolder("ios-ipa-protected").toPath();
        Path outputDir = temp.newFolder("ios-ipa-staged").toPath();
        write(protectedRoot.resolve("products/App.xcarchive/Info.plist"), "plist");
        write(protectedRoot.resolve("products/App.xcarchive/nested.ipa"), "nested-ipa");
        write(protectedRoot.resolve("exports/App.ipa"), "top-ipa");

        List<Path> staged = ArtifactStager.stageIos(protectedRoot, outputDir, new XcarchiveZipper("Linux"));

        assertEquals(2, staged.size());
        assertTrue(Files.isRegularFile(outputDir.resolve("products/App.xcarchive.zip")));
        assertTrue(Files.isRegularFile(outputDir.resolve("exports/App.ipa")));
        assertFalse(Files.exists(outputDir.resolve("products/App.xcarchive/nested.ipa")));
    }

    @Test
    public void testA4_staleOutputClearedBeforeStaging() throws Exception {
        Path protectedDir = temp.newFolder("android-fresh").toPath();
        Path outputDir = temp.newFolder("staged-stale").toPath();
        write(outputDir.resolve("old-stale.apk"), "stale");
        write(outputDir.resolve("old-dir/stale.txt"), "stale");
        write(protectedDir.resolve("fresh.apk"), "fresh");

        ArtifactStager.stageAndroid(protectedDir, outputDir);

        assertFalse(Files.exists(outputDir.resolve("old-stale.apk")));
        assertFalse(Files.exists(outputDir.resolve("old-dir")));
        assertTrue(Files.isRegularFile(outputDir.resolve("fresh.apk")));
    }

    private static Set<String> zipEntries(Path zip) throws IOException {
        Set<String> names = new HashSet<>();
        try (InputStream in = Files.newInputStream(zip);
                ZipInputStream zipIn = new ZipInputStream(in)) {
            ZipEntry entry;
            while ((entry = zipIn.getNextEntry()) != null) {
                names.add(entry.getName());
                zipIn.closeEntry();
            }
        }
        return names;
    }

    private static void write(Path path, String content) throws IOException {
        Files.createDirectories(path.getParent());
        Files.writeString(path, content, StandardCharsets.UTF_8);
    }
}
