package com.yeyuchunlan.codeloombackend.generation.stream;

import java.util.function.Consumer;

/**
 * 增量解析 writeFile 工具参数的 JSON 片段，边收边解码转义并输出路径与文件内容增量。
 * 仅依赖 JSON 字符串语法，不假设字段顺序；未识别字段直接跳过。
 */
public class WriteFileArgsStreamDecoder {

    public record Chunk(String path, String data) {}

    private enum State { START, EXPECT_KEY, IN_KEY, AFTER_KEY, BEFORE_VALUE, IN_STRING, AFTER_VALUE, SKIP_PRIMITIVE, SKIP_NESTED, DONE }

    private enum Target { KEY, PATH, CONTENT, SKIP }

    private final Consumer<Chunk> consumer;
    private final StringBuilder token = new StringBuilder();
    private final StringBuilder prePathContent = new StringBuilder();
    private final StringBuilder contentOut = new StringBuilder();

    private State state = State.START;
    private Target target = Target.SKIP;
    private boolean keyIsPath;
    private boolean keyIsContent;
    private String path;
    private boolean escaped;
    private boolean unicodeMode;
    private int unicodeValue;
    private int unicodeDigits;
    private int nestedDepth;
    private boolean nestedInString;
    private boolean nestedEscaped;
    private char pendingHigh;

    public WriteFileArgsStreamDecoder(Consumer<Chunk> consumer) {
        this.consumer = consumer;
    }

    /**
     * 传入一个 partialArguments 片段，可能切断在任意字符（含转义序列）中间。
     */
    public void accept(String partialArguments) {
        if (partialArguments == null || partialArguments.isEmpty() || state == State.DONE) {
            return;
        }
        for (int i = 0; i < partialArguments.length(); i++) {
            handle(partialArguments.charAt(i));
        }
        if (path != null && contentOut.length() > 0) {
            consumer.accept(new Chunk(path, contentOut.toString()));
            contentOut.setLength(0);
        }
    }

    private void handle(char c) {
        switch (state) {
            case START -> {
                if (c == '{') {
                    state = State.EXPECT_KEY;
                } else if (!Character.isWhitespace(c)) {
                    state = State.DONE;
                }
            }
            case EXPECT_KEY -> {
                if (c == '"') {
                    token.setLength(0);
                    target = Target.KEY;
                    resetEscape();
                    state = State.IN_KEY;
                } else if (c == '}') {
                    state = State.DONE;
                }
            }
            case IN_KEY -> handleStringChar(c, true);
            case AFTER_KEY -> {
                if (c == ':') {
                    state = State.BEFORE_VALUE;
                }
            }
            case BEFORE_VALUE -> {
                if (c == '"') {
                    token.setLength(0);
                    target = keyIsPath ? Target.PATH : keyIsContent ? Target.CONTENT : Target.SKIP;
                    resetEscape();
                    state = State.IN_STRING;
                } else if (c == '{' || c == '[') {
                    nestedDepth = 1;
                    nestedInString = false;
                    nestedEscaped = false;
                    state = State.SKIP_NESTED;
                } else if (!Character.isWhitespace(c)) {
                    state = State.SKIP_PRIMITIVE;
                }
            }
            case IN_STRING -> handleStringChar(c, false);
            case AFTER_VALUE -> {
                if (c == ',') {
                    state = State.EXPECT_KEY;
                } else if (c == '}') {
                    state = State.DONE;
                }
            }
            case SKIP_PRIMITIVE -> {
                if (c == ',') {
                    state = State.EXPECT_KEY;
                } else if (c == '}') {
                    state = State.DONE;
                }
            }
            case SKIP_NESTED -> handleNested(c);
            case DONE -> { }
        }
    }

    private void handleStringChar(char c, boolean isKey) {
        if (unicodeMode) {
            int digit = Character.digit(c, 16);
            if (digit < 0) {
                unicodeMode = false;
                return;
            }
            unicodeValue = (unicodeValue << 4) | digit;
            if (++unicodeDigits == 4) {
                appendDecoded((char) unicodeValue, isKey);
                unicodeMode = false;
            }
            return;
        }
        if (escaped) {
            escaped = false;
            if (c == 'u') {
                unicodeMode = true;
                unicodeValue = 0;
                unicodeDigits = 0;
            } else {
                char decoded = decodeEscape(c);
                if (decoded != 0) {
                    appendDecoded(decoded, isKey);
                }
            }
            return;
        }
        if (c == '\\') {
            escaped = true;
            return;
        }
        if (c == '"') {
            endString(isKey);
            return;
        }
        appendDecoded(c, isKey);
    }

    private void appendDecoded(char c, boolean isKey) {
        if (isKey) {
            token.append(c);
            return;
        }
        if (target == Target.PATH) {
            token.append(c);
            return;
        }
        if (target != Target.CONTENT) {
            return;
        }
        StringBuilder out = path != null ? contentOut : prePathContent;
        if (pendingHigh != 0) {
            if (Character.isLowSurrogate(c)) {
                out.append(pendingHigh).append(c);
                pendingHigh = 0;
                return;
            }
            out.append(pendingHigh);
            pendingHigh = 0;
        }
        if (Character.isHighSurrogate(c)) {
            pendingHigh = c;
            return;
        }
        out.append(c);
    }

    private void flushPendingHigh() {
        if (pendingHigh == 0) {
            return;
        }
        if (path != null) {
            contentOut.append(pendingHigh);
        } else {
            prePathContent.append(pendingHigh);
        }
        pendingHigh = 0;
    }

    private void endString(boolean isKey) {
        if (isKey) {
            String key = token.toString();
            keyIsPath = "relativeFilePath".equals(key);
            keyIsContent = "content".equals(key);
            token.setLength(0);
            state = State.AFTER_KEY;
            return;
        }
        if (target == Target.PATH) {
            path = token.toString();
            token.setLength(0);
            consumer.accept(new Chunk(path, ""));
            if (prePathContent.length() > 0) {
                consumer.accept(new Chunk(path, prePathContent.toString()));
                prePathContent.setLength(0);
            }
        } else if (target == Target.CONTENT) {
            flushPendingHigh();
        }
        state = State.AFTER_VALUE;
    }

    private void handleNested(char c) {
        if (nestedInString) {
            if (nestedEscaped) {
                nestedEscaped = false;
            } else if (c == '\\') {
                nestedEscaped = true;
            } else if (c == '"') {
                nestedInString = false;
            }
            return;
        }
        if (c == '"') {
            nestedInString = true;
        } else if (c == '{' || c == '[') {
            nestedDepth++;
        } else if (c == '}' || c == ']') {
            if (--nestedDepth == 0) {
                state = State.AFTER_VALUE;
            }
        }
    }

    private char decodeEscape(char c) {
        return switch (c) {
            case '"' -> '"';
            case '\\' -> '\\';
            case '/' -> '/';
            case 'b' -> '\b';
            case 'f' -> '\f';
            case 'n' -> '\n';
            case 'r' -> '\r';
            case 't' -> '\t';
            default -> 0;
        };
    }

    private void resetEscape() {
        escaped = false;
        unicodeMode = false;
        unicodeValue = 0;
        unicodeDigits = 0;
    }
}
