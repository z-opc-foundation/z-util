package com.zifang.util.devops.git.operations;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * GitClient URL 凭据注入与编码测试。
 */
public class GitClientSecurityTest {

    @Test
    public void injectAuthPercentEncodesUserAndPassword() {
        String url = "https://github.com/org/repo.git";
        String encoded = GitClient.injectAuth(url, "user@example.com", "p@ss:w/rd #%+?");
        assertEquals("https://user%40example.com:p%40ss%3Aw%2Frd%20%23%25%2B%3F@github.com/org/repo.git",
                encoded);
    }

    @Test
    public void injectAuthHandlesSimpleAndInvalidInputs() {
        assertEquals("https://u:p@github.com/org/repo.git",
                GitClient.injectAuth("https://github.com/org/repo.git", "u", "p"));
        assertNull(GitClient.injectAuth(null, "u", "p"));
        assertEquals("git@github.com:org/repo.git",
                GitClient.injectAuth("git@github.com:org/repo.git", "u", "p"));
    }
}
