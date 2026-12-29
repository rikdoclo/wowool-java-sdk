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

package com.wowool.sdk.internal.json;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wowool.sdk.model.EntitySpan;
import com.wowool.sdk.model.InternalConceptSpan;
import com.wowool.sdk.model.InternalTrace;
import com.wowool.sdk.model.Morpheme;
import com.wowool.sdk.model.ProfileReport;
import com.wowool.sdk.model.RuleProfileEntry;
import com.wowool.sdk.model.SentenceSpan;
import com.wowool.sdk.model.TokenSpan;
import com.wowool.sdk.model.WowoolDocument;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * High-performance JSON parser mapping the native C++ TIR output buffers into
 * typed {@link WowoolDocument}, {@link Morpheme}, {@link InternalTrace}, and
 * {@link ProfileReport} models.
 */
public final class WowoolJsonParser {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private WowoolJsonParser() {
    }

    public static WowoolDocument parse(String text, String rawJson) throws IOException {
        return parse(text, rawJson, null, null, null, null);
    }

    public static WowoolDocument parse(String text, String rawJson, String fallbackId, String metadataJson,
            String internalJson, String profilingJson) throws IOException {
        JsonNode root = MAPPER.readTree(rawJson);

        Optional<String> docId = Optional.empty();
        JsonNode idNode = root.get("id");
        if (idNode != null && !idNode.isNull() && !idNode.asText().isEmpty()) {
            docId = Optional.of(idNode.asText());
        } else if (fallbackId != null && !fallbackId.isEmpty()) {
            docId = Optional.of(fallbackId);
        }

        String language = root.path("language").asText("unknown");
        JsonNode sentencesNode = root.path("sentences");

        List<SentenceSpan> sentences = new ArrayList<>();
        List<EntitySpan> allEntities = new ArrayList<>();
        List<TokenSpan> allTokens = new ArrayList<>();

        int textCharLen = text != null ? text.length() : 0;
        int[] byteToChar = buildByteToCharMap(text);

        if (sentencesNode.isArray()) {
            for (JsonNode sentNode : sentencesNode) {
                if (!sentNode.isArray() || sentNode.size() < 4) {
                    continue;
                }

                int sentByteBegin = sentNode.get(1).asInt();
                int sentByteEnd = sentNode.get(2).asInt();
                int sentBegin = toCharOffset(sentByteBegin, byteToChar, textCharLen);
                int sentEnd = toCharOffset(sentByteEnd, byteToChar, textCharLen);
                String sentText = slice(text, sentBegin, sentEnd);

                Map<String, Object> sentenceAttributes = new LinkedHashMap<>();
                if (sentNode.size() > 4 && sentNode.get(4).isObject()) {
                    sentenceAttributes.putAll(parseAttributes(sentNode.get(4)));
                }

                List<TokenSpan> sentenceTokens = new ArrayList<>();
                List<EntitySpan> sentenceEntities = new ArrayList<>();

                JsonNode annotationsNode = sentNode.get(3);
                if (annotationsNode.isArray()) {
                    for (JsonNode ann : annotationsNode) {
                        if (!ann.isArray() || ann.isEmpty()) {
                            continue;
                        }
                        int annType = ann.get(0).asInt();

                        if (annType == 2 && ann.size() >= 4) {
                            int byteBegin = ann.get(1).asInt();
                            int byteEnd = ann.get(2).asInt();
                            int begin = toCharOffset(byteBegin, byteToChar, textCharLen);
                            int end = toCharOffset(byteEnd, byteToChar, textCharLen);
                            String uri = ann.get(3).asText();

                            if ("Sentence".equalsIgnoreCase(uri)) {
                                if (ann.size() > 4 && ann.get(4).isObject()) {
                                    sentenceAttributes.putAll(parseAttributes(ann.get(4)));
                                }
                                continue;
                            }

                            Map<String, Object> attributes = Collections.emptyMap();
                            if (ann.size() > 4 && ann.get(4).isObject()) {
                                attributes = parseAttributes(ann.get(4));
                            }

                            String literal = slice(text, begin, end);
                            EntitySpan entity = new EntitySpan(uri, literal, begin, end, byteBegin, byteEnd,
                                    attributes);
                            sentenceEntities.add(entity);
                            allEntities.add(entity);
                        } else if (annType == 3 && ann.size() >= 4) {
                            int byteBegin = ann.get(1).asInt();
                            int byteEnd = ann.get(2).asInt();
                            int begin = toCharOffset(byteBegin, byteToChar, textCharLen);
                            int end = toCharOffset(byteEnd, byteToChar, textCharLen);
                            String literal = ann.get(3).asText();

                            List<String> flags = new ArrayList<>();
                            if (ann.size() > 4 && ann.get(4).isArray()) {
                                for (JsonNode f : ann.get(4)) {
                                    flags.add(f.asText());
                                }
                            }

                            List<Morpheme> morphology = parseMorphologyList(ann.size() > 5 ? ann.get(5) : null);
                            String lemma = morphology.isEmpty() ? null : morphology.getFirst().lemma();
                            String pos = morphology.isEmpty() ? null : morphology.getFirst().pos();
                            String stem = lemma;

                            TokenSpan token = new TokenSpan(literal, lemma, pos, stem, begin, end, byteBegin, byteEnd,
                                    flags, morphology);
                            sentenceTokens.add(token);
                            allTokens.add(token);
                        }
                    }
                }

                Map<String, Object> finalSentAttrs = sentenceAttributes.isEmpty()
                        ? Collections.emptyMap()
                        : Collections.unmodifiableMap(sentenceAttributes);
                sentences.add(new SentenceSpan(sentBegin, sentEnd, sentByteBegin, sentByteEnd, sentText, sentenceTokens,
                        sentenceEntities, finalSentAttrs));
            }
        }

        Optional<String> optMeta = (metadataJson == null || metadataJson.isBlank())
                ? Optional.empty()
                : Optional.of(metadataJson);
        Optional<String> optInternalJson = (internalJson == null || internalJson.isBlank())
                ? Optional.empty()
                : Optional.of(internalJson);
        Optional<String> optProfJson = (profilingJson == null || profilingJson.isBlank())
                ? Optional.empty()
                : Optional.of(profilingJson);

        Optional<InternalTrace> optTrace = optInternalJson.isPresent()
                ? Optional.of(parseInternalTrace(text, internalJson, byteToChar))
                : Optional.empty();
        Optional<ProfileReport> optProfile = optProfJson.isPresent()
                ? Optional.of(parseProfileReport(profilingJson))
                : Optional.empty();

        return new WowoolDocument(text, language, sentences, allEntities, allTokens, rawJson, docId, optMeta,
                optInternalJson, optProfJson, optTrace, optProfile);
    }

    public static InternalTrace parseInternalTrace(String text, String internalJson) throws IOException {
        return parseInternalTrace(text, internalJson, buildByteToCharMap(text));
    }

    private static InternalTrace parseInternalTrace(String text, String internalJson, int[] byteToChar)
            throws IOException {
        JsonNode root = MAPPER.readTree(internalJson);
        int textCharLen = text != null ? text.length() : 0;

        List<InternalConceptSpan> concepts = new ArrayList<>();
        JsonNode sentencesNode = root.path("sentences");
        if (sentencesNode.isArray()) {
            for (JsonNode sentNode : sentencesNode) {
                if (!sentNode.isArray() || sentNode.size() < 4) {
                    continue;
                }
                JsonNode annotationsNode = sentNode.get(3);
                if (!annotationsNode.isArray()) {
                    continue;
                }
                for (JsonNode ann : annotationsNode) {
                    if (!ann.isArray() || ann.size() < 4 || ann.get(0).asInt() != 2) {
                        continue;
                    }
                    int byteBegin = ann.get(1).asInt();
                    int byteEnd = ann.get(2).asInt();
                    int begin = toCharOffset(byteBegin, byteToChar, textCharLen);
                    int end = toCharOffset(byteEnd, byteToChar, textCharLen);
                    String uri = ann.get(3).asText();
                    String literal = slice(text, begin, end);

                    Map<String, Object> attrs = (ann.size() > 4 && ann.get(4).isObject())
                            ? parseAttributes(ann.get(4))
                            : Collections.emptyMap();

                    boolean deleted = false;
                    boolean filtered = false;
                    boolean imported = false;
                    if (ann.size() > 5 && ann.get(5).isObject()) {
                        JsonNode statusNode = ann.get(5);
                        deleted = isFlagTrue(statusNode.get("deleted"));
                        filtered = isFlagTrue(statusNode.get("filtered"));
                        imported = isFlagTrue(statusNode.get("import"));
                    }

                    concepts.add(new InternalConceptSpan(uri, literal, begin, end, byteBegin, byteEnd, attrs, deleted,
                            filtered, imported));
                }
            }
        }

        Map<String, String> streams = new LinkedHashMap<>();
        JsonNode streamsNode = root.path("streams");
        if (streamsNode.isArray()) {
            for (JsonNode streamObj : streamsNode) {
                if (streamObj.isObject()) {
                    String type = streamObj.path("type").asText("");
                    String streamText = streamObj.path("text").asText("");
                    if (!type.isEmpty()) {
                        streams.put(type, streamText);
                    }
                }
            }
        }

        return new InternalTrace(concepts, streams);
    }

    public static ProfileReport parseProfileReport(String profilingJson) throws IOException {
        JsonNode root = MAPPER.readTree(profilingJson);
        JsonNode profileNode = root.path("profile");

        Map<String, Object> matches = Collections.emptyMap();
        JsonNode matchesNode = profileNode.path("matches");
        if (matchesNode.isObject()) {
            matches = parseAttributes(matchesNode);
        }

        List<RuleProfileEntry> entries = new ArrayList<>();
        JsonNode filesNode = profileNode.path("rules").path("files");
        if (filesNode.isObject()) {
            Iterator<Map.Entry<String, JsonNode>> fileIter = filesNode.fields();
            while (fileIter.hasNext()) {
                Map.Entry<String, JsonNode> fileEntry = fileIter.next();
                String sourceFile = fileEntry.getKey();
                JsonNode locationsNode = fileEntry.getValue().path("locations");
                if (locationsNode.isArray()) {
                    for (JsonNode loc : locationsNode) {
                        int line = loc.path("line").asInt(0);
                        int triggered = loc.path("triggered").asInt(0);
                        double nanosec = loc.path("nanosec").asDouble(0.0);

                        Map<String, Integer> hits = new LinkedHashMap<>();
                        JsonNode hitsNode = loc.path("hits");
                        if (hitsNode.isObject()) {
                            Iterator<Map.Entry<String, JsonNode>> hitIter = hitsNode.fields();
                            while (hitIter.hasNext()) {
                                Map.Entry<String, JsonNode> hitEntry = hitIter.next();
                                int cnt = hitEntry.getValue().path("cnt").asInt(0);
                                hits.put(hitEntry.getKey(), cnt);
                            }
                        }

                        entries.add(new RuleProfileEntry(sourceFile, line, triggered, nanosec, hits));
                    }
                }
            }
        }

        return new ProfileReport(entries, matches);
    }

    public static List<String> parseStringList(String jsonArray) throws IOException {
        if (jsonArray == null || jsonArray.isBlank()) {
            return List.of();
        }
        JsonNode root = MAPPER.readTree(jsonArray);
        if (!root.isArray()) {
            return List.of();
        }
        List<String> items = new ArrayList<>(root.size());
        for (JsonNode item : root) {
            if (item != null && !item.isNull()) {
                items.add(item.asText());
            }
        }
        return List.copyOf(items);
    }

    public static JsonNode readTree(String json) throws IOException {
        return MAPPER.readTree(json);
    }

    private static List<Morpheme> parseMorphologyList(JsonNode morphListNode) {
        if (morphListNode == null || !morphListNode.isArray() || morphListNode.isEmpty()) {
            return List.of();
        }
        List<Morpheme> list = new ArrayList<>(morphListNode.size());
        for (JsonNode morphNode : morphListNode) {
            Morpheme m = parseMorpheme(morphNode);
            if (m != null) {
                list.add(m);
            }
        }
        return List.copyOf(list);
    }

    private static Morpheme parseMorpheme(JsonNode morphNode) {
        if (morphNode == null || !morphNode.isArray() || morphNode.isEmpty()) {
            return null;
        }
        String lemma = morphNode.get(0).asText("");
        String pos = morphNode.size() > 1 ? morphNode.get(1).asText("") : "";

        List<String> properties = new ArrayList<>();
        List<Morpheme> components = new ArrayList<>();

        for (int i = 2; i < morphNode.size(); i++) {
            JsonNode elem = morphNode.get(i);
            if (elem.isTextual()) {
                properties.add(elem.asText());
            } else if (elem.isArray()) {
                for (JsonNode childNode : elem) {
                    Morpheme child = parseMorpheme(childNode);
                    if (child != null) {
                        components.add(child);
                    }
                }
            }
        }

        return new Morpheme(lemma, pos, properties, components);
    }

    private static boolean isFlagTrue(JsonNode node) {
        if (node == null || node.isNull()) {
            return false;
        }
        if (node.isBoolean()) {
            return node.asBoolean();
        }
        if (node.isArray() && !node.isEmpty()) {
            return "true".equalsIgnoreCase(node.get(0).asText());
        }
        return "true".equalsIgnoreCase(node.asText());
    }

    /**
     * Builds a fast lookup table mapping UTF-8 byte offsets to Java UTF-16 char
     * offsets. Returns null if the text is pure ASCII (fast-path where byteOffset
     * == charOffset).
     */
    static int[] buildByteToCharMap(String text) {
        if (text == null || text.isEmpty()) {
            return null;
        }
        int charLen = text.length();
        boolean hasNonAscii = false;
        for (int i = 0; i < charLen; i++) {
            if (text.charAt(i) >= 0x80) {
                hasNonAscii = true;
                break;
            }
        }
        if (!hasNonAscii) {
            return null;
        }

        int totalBytes = 0;
        for (int i = 0; i < charLen; i++) {
            char c = text.charAt(i);
            if (c <= 0x7F) {
                totalBytes += 1;
            } else if (c <= 0x7FF) {
                totalBytes += 2;
            } else if (Character.isHighSurrogate(c) && i + 1 < charLen
                    && Character.isLowSurrogate(text.charAt(i + 1))) {
                totalBytes += 4;
                i++;
            } else {
                totalBytes += 3;
            }
        }

        int[] byteToChar = new int[totalBytes + 1];
        int byteIdx = 0;
        for (int i = 0; i < charLen; i++) {
            char c = text.charAt(i);
            if (c <= 0x7F) {
                byteToChar[byteIdx++] = i;
            } else if (c <= 0x7FF) {
                byteToChar[byteIdx++] = i;
                byteToChar[byteIdx++] = i;
            } else if (Character.isHighSurrogate(c) && i + 1 < charLen
                    && Character.isLowSurrogate(text.charAt(i + 1))) {
                byteToChar[byteIdx++] = i;
                byteToChar[byteIdx++] = i;
                byteToChar[byteIdx++] = i;
                byteToChar[byteIdx++] = i;
                i++;
            } else {
                byteToChar[byteIdx++] = i;
                byteToChar[byteIdx++] = i;
                byteToChar[byteIdx++] = i;
            }
        }
        byteToChar[byteIdx] = charLen;
        return byteToChar;
    }

    private static int toCharOffset(int byteOffset, int[] byteToChar, int charLen) {
        if (byteToChar == null) {
            return Math.max(0, Math.min(byteOffset, charLen));
        }
        if (byteOffset <= 0) {
            return 0;
        }
        if (byteOffset >= byteToChar.length) {
            return charLen;
        }
        return byteToChar[byteOffset];
    }

    private static String slice(String text, int begin, int end) {
        if (text == null) {
            return "";
        }
        int safeBegin = Math.max(0, Math.min(begin, text.length()));
        int safeEnd = Math.max(safeBegin, Math.min(end, text.length()));
        return text.substring(safeBegin, safeEnd);
    }

    private static Map<String, Object> parseAttributes(JsonNode node) {
        if (node == null || !node.isObject() || node.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<String, Object> map = new LinkedHashMap<>();
        Iterator<Map.Entry<String, JsonNode>> fields = node.fields();
        while (fields.hasNext()) {
            Map.Entry<String, JsonNode> entry = fields.next();
            map.put(entry.getKey(), convertNode(entry.getValue()));
        }
        return Collections.unmodifiableMap(map);
    }

    private static Object convertNode(JsonNode node) {
        if (node == null || node.isNull()) {
            return null;
        }
        if (node.isTextual()) {
            return node.asText();
        }
        if (node.isBoolean()) {
            return node.asBoolean();
        }
        if (node.isNumber()) {
            return node.numberValue();
        }
        if (node.isArray()) {
            List<Object> list = new ArrayList<>();
            for (JsonNode elem : node) {
                list.add(convertNode(elem));
            }
            return Collections.unmodifiableList(list);
        }
        if (node.isObject()) {
            return parseAttributes(node);
        }
        return node.asText();
    }
}
