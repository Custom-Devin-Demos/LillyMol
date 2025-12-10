package com.lillymol.utilities.tokenizer;

/**
 * Java port of IWTokeniser from C++.
 * Provides tokenization of strings with support for:
 * - Variable delimiters (space, tab, comma, custom chars)
 * - Quoted token parsing with state machine logic
 * - Empty field handling between consecutive delimiters
 */
public class IWTokenizer {
    private final String buffer;
    private int position;
    private boolean emptyFieldsValid;
    private boolean quotedTokens;
    private boolean inQuote;
    private char separator;

    private static final char DQUOTE = '"';

    public IWTokenizer(String buffer) {
        this.buffer = buffer;
        this.position = 0;
        this.emptyFieldsValid = false;
        this.quotedTokens = false;
        this.inQuote = false;
        this.separator = ' ';
    }

    public void setSeparator(char sep) {
        this.separator = sep;
    }

    public void setQuotedTokens(boolean enabled) {
        this.quotedTokens = enabled;
    }

    public void setEmptyFieldsValid(boolean enabled) {
        this.emptyFieldsValid = enabled;
    }

    /**
     * Get the next token from the buffer.
     * @return the next token, or null if no more tokens
     */
    public String nextToken() {
        if (position >= buffer.length()) {
            return null;
        }

        if (quotedTokens) {
            return nextTokenWithQuotes();
        }

        if (emptyFieldsValid) {
            return nextWordSingleDelimiter();
        }

        return nextWord();
    }

    /**
     * Standard word extraction - skips consecutive delimiters.
     */
    private String nextWord() {
        int len = buffer.length();

        // Skip leading separators
        while (position < len && buffer.charAt(position) == separator) {
            position++;
        }

        if (position >= len) {
            return null;
        }

        int start = position;

        // Find end of token
        while (position < len && buffer.charAt(position) != separator) {
            position++;
        }

        return buffer.substring(start, position);
    }

    /**
     * Single delimiter mode - consecutive delimiters create empty tokens.
     */
    private String nextWordSingleDelimiter() {
        int len = buffer.length();

        if (position >= len) {
            return null;
        }

        int start = position;

        // Find end of token
        while (position < len && buffer.charAt(position) != separator) {
            position++;
        }

        String token = buffer.substring(start, position);

        // Skip the delimiter
        if (position < len) {
            position++;
        }

        return token;
    }

    /**
     * Quoted token extraction - handles double-quoted strings.
     */
    private String nextTokenWithQuotes() {
        int len = buffer.length();
        int iprev = position;

        for (; position < len; position++) {
            char c = buffer.charAt(position);

            if (c == DQUOTE) {
                inQuote = !inQuote;
            } else if (inQuote) {
                // Inside quote, continue
            } else if (c == separator) {
                String token;
                // Check if token was quoted
                if (position > iprev && buffer.charAt(position - 1) == DQUOTE && buffer.charAt(iprev) == DQUOTE) {
                    token = buffer.substring(iprev + 1, position - 1);
                } else {
                    token = buffer.substring(iprev, position);
                }
                position++;
                return token;
            }
        }

        if (len == 0) {
            return null;
        }

        // Handle last token
        String token;
        if (buffer.charAt(iprev) == DQUOTE && position > iprev && buffer.charAt(position - 1) == DQUOTE) {
            token = buffer.substring(iprev + 1, position - 1);
        } else {
            token = buffer.substring(iprev, position);
        }

        return token;
    }

    /**
     * Count the number of words in a string using standard word splitting.
     */
    public static int countWords(String buffer, char separator) {
        if (buffer == null || buffer.isEmpty()) {
            return 0;
        }

        int count = 0;
        boolean inWord = false;
        int len = buffer.length();

        for (int i = 0; i < len; i++) {
            if (buffer.charAt(i) == separator) {
                if (inWord) {
                    inWord = false;
                }
            } else {
                if (!inWord) {
                    inWord = true;
                    count++;
                }
            }
        }

        return count;
    }

    /**
     * Count words with single delimiter mode - consecutive delimiters create empty tokens.
     */
    public static int countWordsSingleDelimiter(String buffer, char separator) {
        if (buffer == null || buffer.isEmpty()) {
            return 0;
        }

        int count = 1;
        int len = buffer.length();

        for (int i = 0; i < len; i++) {
            if (buffer.charAt(i) == separator) {
                count++;
            }
        }

        return count;
    }

    /**
     * Count tokens in a quoted string.
     */
    public static int countTokensInQuotedString(String buffer, char separator, int lineNo) {
        if (buffer == null || buffer.isEmpty()) {
            return 0;
        }

        int count = 1;
        int len = buffer.length();
        boolean inQuote = buffer.charAt(0) == DQUOTE;

        for (int i = 1; i < len; i++) {
            char c = buffer.charAt(i);

            if (c == DQUOTE) {
                inQuote = !inQuote;
            } else if (inQuote) {
                // Inside quote, continue
            } else if (c == separator) {
                count++;
            }
        }

        if (inQuote) {
            System.err.println("tokens_in_quoted_string:warning still quoted '" + buffer + "' line " + lineNo);
        }

        return count;
    }

    /**
     * Count tokens with backslashed separators.
     */
    public static int countTokensWithBackslashedSeparator(String buffer, char separator) {
        if (buffer == null || buffer.isEmpty()) {
            return 0;
        }

        int count = 0;
        int len = buffer.length();
        boolean previousWasBackslash = false;

        for (int i = 0; i < len; i++) {
            char c = buffer.charAt(i);

            if (c == separator) {
                if (!previousWasBackslash) {
                    count++;
                }
                previousWasBackslash = false;
            } else if (c == '\\' && !previousWasBackslash) {
                previousWasBackslash = true;
            } else {
                previousWasBackslash = false;
            }
        }

        return count;
    }

    /**
     * Get word at specific index using standard word splitting.
     */
    public static String getWord(String buffer, int index, char separator) {
        IWTokenizer tokenizer = new IWTokenizer(buffer);
        tokenizer.setSeparator(separator);

        String token = null;
        for (int i = 0; i <= index; i++) {
            token = tokenizer.nextToken();
            if (token == null) {
                return null;
            }
        }
        return token;
    }

    /**
     * Get word at specific index using single delimiter mode.
     */
    public static String getWordSingleDelimiter(String buffer, int index, char separator) {
        IWTokenizer tokenizer = new IWTokenizer(buffer);
        tokenizer.setSeparator(separator);
        tokenizer.setEmptyFieldsValid(true);

        String token = null;
        for (int i = 0; i <= index; i++) {
            token = tokenizer.nextToken();
            if (token == null) {
                return null;
            }
        }
        return token;
    }

    /**
     * Reset the tokenizer to the beginning of the buffer.
     */
    public void reset() {
        this.position = 0;
        this.inQuote = false;
    }

    /**
     * Check if there are more tokens available.
     */
    public boolean hasMoreTokens() {
        return position < buffer.length();
    }
}
