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

/**
 * Immutable configuration options for compiling {@code .wow} rule sources via
 * {@link DomainCompiler} ({@code tir_api_compile_domain}).
 *
 * @param strict
 *            Perform strict parsing of the Wowool rule DSL
 * @param force
 *            Force a full rebuild of the target {@code .dom} file
 * @param parseOnly
 *            Perform syntax and semantic validation only without writing a
 *            {@code .dom} file to disk
 * @param unitTest
 *            Execute embedded {@code @test} annotations during compilation
 * @param disablePluginCalls
 *            Disable native plugin calls during compilation
 * @param threads
 *            Number of compilation worker threads (default {@code 4})
 * @param ignoreCodes
 *            Compiler warning/error bitmask to ignore (default {@code 0})
 * @since 2.3.0
 */
public record CompilerOptions(boolean strict, boolean force, boolean parseOnly, boolean unitTest,
        boolean disablePluginCalls, int threads, int ignoreCodes) {

    private static final CompilerOptions DEFAULTS = new CompilerOptions(false, true, false, false, false, 4, 0);
    private static final CompilerOptions PARSE_ONLY = new CompilerOptions(false, true, true, false, false, 1, 0);

    public CompilerOptions {
        if (threads <= 0) {
            throw new IllegalArgumentException("threads must be >= 1, got: " + threads);
        }
    }

    /**
     * Standard compilation settings ({@code force=true}, {@code strict=false}).
     *
     * @return Default {@link CompilerOptions}
     */
    public static CompilerOptions defaults() {
        return DEFAULTS;
    }

    /**
     * In-memory syntax and semantic validation mode ({@code parse_only=true}, zero
     * disk output).
     *
     * @return Parse-only {@link CompilerOptions}
     */
    public static CompilerOptions parseOnlyOption() {
        return PARSE_ONLY;
    }

    public static Builder builder() {
        return new Builder();
    }

    /**
     * Fluent builder for {@link CompilerOptions}.
     */
    public static final class Builder {
        private boolean strict = false;
        private boolean force = true;
        private boolean parseOnly = false;
        private boolean unitTest = false;
        private boolean disablePluginCalls = false;
        private int threads = 4;
        private int ignoreCodes = 0;

        private Builder() {
        }

        public Builder strict(boolean strict) {
            this.strict = strict;
            return this;
        }

        public Builder force(boolean force) {
            this.force = force;
            return this;
        }

        public Builder parseOnly(boolean parseOnly) {
            this.parseOnly = parseOnly;
            return this;
        }

        public Builder unitTest(boolean unitTest) {
            this.unitTest = unitTest;
            return this;
        }

        public Builder disablePluginCalls(boolean disablePluginCalls) {
            this.disablePluginCalls = disablePluginCalls;
            return this;
        }

        public Builder threads(int threads) {
            this.threads = threads;
            return this;
        }

        public Builder ignoreCodes(int ignoreCodes) {
            this.ignoreCodes = ignoreCodes;
            return this;
        }

        public CompilerOptions build() {
            return new CompilerOptions(strict, force, parseOnly, unitTest, disablePluginCalls, threads, ignoreCodes);
        }
    }
}
