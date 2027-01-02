// NUV-SEC-001 (2027-01-02): reviewed remediation of 9 OSV advisories in
// transitive build-classpath dependencies of the Android Gradle Plugin.
// OSV re-audit on 2027-01-02: every forced version below has 0 advisories
// (bcprov/bcpkix/bcutil 1.85, jose4j 0.9.6, jdom2 2.0.6.1,
// guava 33.7.2-jre, commons-lang3 3.18.0, httpclient/httpmime 4.5.14).
// force() only applies when a coordinate is requested; it adds no runtime
// dependency. Keep the Bouncy Castle trio and HttpClient pair aligned.
buildscript {
    configurations.named("classpath") {
        resolutionStrategy {
            force(
                "org.bouncycastle:bcprov-jdk18on:1.85",
                "org.bouncycastle:bcpkix-jdk18on:1.85",
                "org.bouncycastle:bcutil-jdk18on:1.85",
                "org.bitbucket.b_c:jose4j:0.9.6",
                "org.jdom:jdom2:2.0.6.1",
                "com.google.guava:guava:33.7.2-jre",
                "org.apache.commons:commons-lang3:3.18.0",
                "org.apache.httpcomponents:httpclient:4.5.14",
                "org.apache.httpcomponents:httpmime:4.5.14",
                "org.apache.httpcomponents:httpcomponents-client:4.5.14",
                // Prevent checker-qual downgrade to 2.5.8 once
                // error_prone_annotations 2.50.0 no longer pulls 3.43.0.
                "org.checkerframework:checker-qual:3.43.0",
            )
        }
    }
}

plugins {
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.compose) apply false
}

// NUV-SEC-001: same reviewed versions for any project configuration that
// requests these coordinates (test/runtime), not only the plugin classpath.
allprojects {
    configurations.configureEach {
        resolutionStrategy {
            force(
                "org.bouncycastle:bcprov-jdk18on:1.85",
                "org.bouncycastle:bcpkix-jdk18on:1.85",
                "org.bouncycastle:bcutil-jdk18on:1.85",
                "org.bitbucket.b_c:jose4j:0.9.6",
                "org.jdom:jdom2:2.0.6.1",
                "com.google.guava:guava:33.7.2-jre",
                "org.apache.commons:commons-lang3:3.18.0",
                "org.apache.httpcomponents:httpclient:4.5.14",
                "org.apache.httpcomponents:httpmime:4.5.14",
                "org.apache.httpcomponents:httpcomponents-client:4.5.14",
                // Prevent checker-qual downgrade to 2.5.8 once
                // error_prone_annotations 2.50.0 no longer pulls 3.43.0.
                "org.checkerframework:checker-qual:3.43.0",
            )
        }
    }
}
