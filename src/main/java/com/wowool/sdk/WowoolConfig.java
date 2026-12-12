/*
 * Copyright (c) 2026 Rik Doclo. All rights reserved.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.wowool.sdk;

import com.wowool.sdk.internal.ffi.WowoolPaths;

import java.nio.file.Path;

/**
 * Configuration options for initializing the {@link WowoolEngine}.
 *
 * @param licenseKey
 *            The commercial Wowool SDK key
 * @param dylibDir
 *            Directory containing the native Wowool shared libraries
 * @param wowoolRoot
 *            Directory containing the language models (lxware/wowool)
 */
public record WowoolConfig(String licenseKey, Path dylibDir, Path wowoolRoot) {

    /** Returns the configured paths with the license key redacted. */
    @Override
    public String toString() {
        return "WowoolConfig[licenseKey=[REDACTED], dylibDir=" + dylibDir + ", wowoolRoot=" + wowoolRoot + "]";
    }
    public static Builder builder() {
        return new Builder();
    }

    public static WowoolConfig defaults() {
        return builder().build();
    }

    public static final class Builder {
        private String licenseKey;
        private Path dylibDir;
        private Path wowoolRoot;

        public Builder licenseKey(String licenseKey) {
            this.licenseKey = licenseKey;
            return this;
        }

        public Builder dylibDir(Path dylibDir) {
            this.dylibDir = dylibDir;
            return this;
        }

        public Builder wowoolRoot(Path wowoolRoot) {
            this.wowoolRoot = wowoolRoot;
            return this;
        }

        public WowoolConfig build() {
            String key = (licenseKey != null && !licenseKey.isBlank()) ? licenseKey : WowoolPaths.resolveLicenseKey();

            Path root = wowoolRoot;
            Path dylibs = dylibDir;

            if (root == null || dylibs == null) {
                try {
                    if (root == null) {
                        root = WowoolPaths.resolveWowoolRoot();
                    }
                    if (dylibs == null) {
                        dylibs = WowoolPaths.resolveDylibDir();
                    }
                } catch (WowoolException ex) {
                    boolean autoInstall = Boolean.parseBoolean(System.getProperty("wowool.auto.install",
                            System.getenv().getOrDefault("WOWOOL_AUTO_INSTALL", "true")));

                    // Skip dynamic network download in headless CI environments unless explicitly
                    // requested
                    boolean isCi = System.getenv("CI") != null || System.getenv("GITHUB_ACTIONS") != null;
                    boolean allowInCi = Boolean.parseBoolean(System.getProperty("wowool.ci.install", "false"));

                    if (autoInstall && (!isCi || allowInCi)) {
                        try {
                            com.wowool.sdk.installer.WowoolInstaller.installIfNeeded();
                            if (root == null) {
                                root = WowoolPaths.resolveWowoolRoot();
                            }
                            if (dylibs == null) {
                                dylibs = WowoolPaths.resolveDylibDir();
                            }
                        } catch (Exception installEx) {
                            throw new WowoolException(ex.getMessage() + "\nAuto-installation attempted but failed: "
                                    + installEx.getMessage(), ex);
                        }
                    } else {
                        throw ex;
                    }
                }
            }

            return new WowoolConfig(key, dylibs, root);
        }
    }
}
