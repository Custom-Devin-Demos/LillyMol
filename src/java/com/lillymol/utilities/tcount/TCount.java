package com.lillymol.utilities.tcount;

import com.lillymol.utilities.tokenizer.IWTokenizer;
import org.apache.commons.cli.*;

import java.io.*;
import java.util.*;

/**
 * Java port of tcount utility from C++.
 * Token counting utility - like wc but for tabular files.
 * Counts the number of tokens on each line and reports statistics.
 */
public class TCount {
    private static final String PROG_NAME = "tcount";

    private int verbose = 0;
    private int recordsToProcess = 0;
    private long offsetFromEof = 0;
    private boolean abortOnDifferentTokenCount = false;
    private boolean reportDifferentTokenCount = false;
    private boolean reportDifferentFromFirstRecord = false;
    private char tokenDelimiter = ' ';
    private char outputTokenDelimiter = ' ';
    private boolean consecutiveDelimitersMeanEmptyWords = false;
    private char recordDelimiter = '\n';
    private boolean writeReportedRecordsToCerr = false;
    private String newFnameUnreported = null;
    private String newFnameReported = null;
    private PrintWriter unreportedStream = null;
    private PrintWriter reportedStream = null;
    private boolean reportNonRectangularFiles = false;
    private int nonRectangularFilesFound = 0;
    private boolean dataIsQuotedTokens = false;
    private PrintWriter streamForCount = null;
    private int tokenLengthN = 0;
    private long[] accTokenLengthSum = null;
    private long[] accTokenLengthCount = null;
    private int[] accTokenLengthMin = null;
    private int[] accTokenLengthMax = null;
    private int[] zeroLength = null;
    private boolean containsBackslashedSeparators = false;

    private Map<Integer, List<PrintWriter>> streamsForTokenCount = new HashMap<>();

    private Map<Integer, Integer> tokenCounts = new TreeMap<>();
    private long recordLengthSum = 0;
    private long recordLengthCount = 0;
    private int recordLengthMin = Integer.MAX_VALUE;
    private int recordLengthMax = Integer.MIN_VALUE;

    public static void main(String[] args) {
        TCount tcount = new TCount();
        int rc = tcount.run(args);
        System.exit(rc);
    }

    private void usage(int rc) {
        System.err.println("Usage: " + PROG_NAME + " <options> <fname1> <fname2> ...");
        System.err.println("  -n <number>       process only the first <number> records from each file");
        System.err.println("  -e <offset>       start processing <offset> bytes before EOF");
        System.err.println("  -r                report different token count from previous record");
        System.err.println("  -f                report different token count from first record");
        System.err.println("  -R <name>         write reported   records to <name>");
        System.err.println("  -U <name>         write unreported records to <name>");
        System.err.println("  -t <count>        write records with <count> tokens to -T <fname>");
        System.err.println("  -T <fname>        file name for corresponding -t");
        System.err.println("  -o <char>         when writing -T files, use <char> as output delimiter");
        System.err.println("  -C <fname>        write a descriptor file of 'line.number tcount'");
        System.err.println("  -b                abort on different token count from previous record");
        System.err.println("  -w                write reported records to stderr");
        System.err.println("  -d <delim>        delimiter is any character, or a token word(e.g. 'tab'). (default ' ')");
        System.err.println("  -c <delim>        record delimiter (default \\n)");
        System.err.println("  -u                consecutive delimiters mean empty words in between");
        System.err.println("  -g                report non rectangular files");
        System.err.println("  -q                data is quoted tokens");
        System.err.println("  -k                data may contain backslashed token separators");
        System.err.println("  -L <n>            compute per-token length statistics for first N columns");
        System.err.println("  -v                verbose output");
        System.exit(rc);
    }

    private char charNameToChar(String name) {
        if (name == null || name.isEmpty()) {
            return '\0';
        }
        String lower = name.toLowerCase();
        switch (lower) {
            case "tab":
                return '\t';
            case "space":
                return ' ';
            case "comma":
                return ',';
            case "vbar":
            case "pipe":
                return '|';
            case "colon":
                return ':';
            case "semicolon":
                return ';';
            default:
                if (name.length() == 1) {
                    return name.charAt(0);
                }
                return '\0';
        }
    }

    private int run(String[] args) {
        Options options = new Options();
        options.addOption("n", true, "process only the first <number> records");
        options.addOption("e", true, "start processing <offset> bytes before EOF");
        options.addOption("r", false, "report different token count from previous record");
        options.addOption("f", false, "report different token count from first record");
        options.addOption("R", true, "write reported records to <name>");
        options.addOption("U", true, "write unreported records to <name>");
        options.addOption("t", true, "write records with <count> tokens to -T <fname>");
        options.addOption("T", true, "file name for corresponding -t");
        options.addOption("o", true, "output delimiter for -T files");
        options.addOption("C", true, "write descriptor file of 'line.number tcount'");
        options.addOption("b", false, "abort on different token count");
        options.addOption("w", false, "write reported records to stderr");
        options.addOption("d", true, "token delimiter");
        options.addOption("c", true, "record delimiter");
        options.addOption("u", false, "consecutive delimiters mean empty words");
        options.addOption("g", false, "report non rectangular files");
        options.addOption("q", false, "data is quoted tokens");
        options.addOption("k", false, "data may contain backslashed separators");
        options.addOption("L", true, "per-token length statistics for N columns");
        options.addOption("v", false, "verbose output");
        options.addOption("h", "help", false, "show help");

        CommandLineParser parser = new DefaultParser();
        CommandLine cl;

        try {
            cl = parser.parse(options, args);
        } catch (ParseException e) {
            System.err.println("Error parsing command line: " + e.getMessage());
            usage(2);
            return 2;
        }

        if (cl.hasOption("h")) {
            usage(0);
        }

        if (cl.hasOption("v")) {
            verbose++;
        }

        if (cl.hasOption("d")) {
            String tmp = cl.getOptionValue("d");
            char c = charNameToChar(tmp);
            if (c == '\0') {
                System.err.println("Sorry, the delimiter character can be one character only, or one of a list of tokens.");
                usage(13);
            }
            tokenDelimiter = c;
        }

        if (cl.hasOption("c")) {
            String c = cl.getOptionValue("c");
            if (c.length() > 1) {
                System.err.println("Sorry, the record delimiter can be 1 character at most");
                usage(15);
            }
            recordDelimiter = c.charAt(0);
            if (verbose > 0) {
                System.err.println("Record delimiter is '" + recordDelimiter + "'");
            }
        }

        if (cl.hasOption("u")) {
            consecutiveDelimitersMeanEmptyWords = true;
            if (verbose > 0) {
                System.err.println("Consecutive delimiters mean empty words in between adjacent delimiters");
            }
        }

        if (cl.hasOption("q")) {
            dataIsQuotedTokens = true;
            if (verbose > 0) {
                System.err.println("Data is quoted tokens");
            }
        }

        if (cl.hasOption("n")) {
            try {
                recordsToProcess = Integer.parseInt(cl.getOptionValue("n"));
                if (recordsToProcess <= 0) {
                    throw new NumberFormatException();
                }
            } catch (NumberFormatException e) {
                System.err.println("The -n option requires a positive whole number");
                usage(1);
            }
            if (verbose > 0) {
                System.err.println("Will read only the first " + recordsToProcess + " records from each file");
            }
        }

        if (cl.hasOption("L")) {
            try {
                tokenLengthN = Integer.parseInt(cl.getOptionValue("L"));
                if (tokenLengthN < 1) {
                    throw new NumberFormatException();
                }
            } catch (NumberFormatException e) {
                System.err.println("The number of columns for which you want length stats (-L) must be a whole +ve number");
                usage(1);
            }
            accTokenLengthSum = new long[tokenLengthN];
            accTokenLengthCount = new long[tokenLengthN];
            accTokenLengthMin = new int[tokenLengthN];
            accTokenLengthMax = new int[tokenLengthN];
            zeroLength = new int[tokenLengthN];
            Arrays.fill(accTokenLengthMin, Integer.MAX_VALUE);
            Arrays.fill(accTokenLengthMax, Integer.MIN_VALUE);
        }

        if (cl.hasOption("e")) {
            try {
                offsetFromEof = Long.parseLong(cl.getOptionValue("e"));
                if (offsetFromEof < 3) {
                    throw new NumberFormatException();
                }
            } catch (NumberFormatException e) {
                System.err.println("Must specify a valid offset from eof");
                usage(8);
            }
            if (verbose > 0) {
                System.err.println("Will start processing " + offsetFromEof + " bytes from eof");
            }
        }

        if (cl.hasOption("b")) {
            abortOnDifferentTokenCount = true;
            if (verbose > 0) {
                System.err.println("Will stop processing on a differing token count");
            }
        }

        if (cl.hasOption("r")) {
            reportDifferentTokenCount = true;
            if (verbose > 0) {
                System.err.println("Will report all instances where token count is different from previous record");
            }
        }

        if (cl.hasOption("f")) {
            reportDifferentFromFirstRecord = true;
            if (verbose > 0) {
                System.err.println("Will report instances where token count is different from first record");
            }
        }

        if (cl.hasOption("g")) {
            reportNonRectangularFiles = true;
            if (verbose > 0) {
                System.err.println("Will report non-rectangular files");
            }
        }

        if (cl.hasOption("k")) {
            containsBackslashedSeparators = true;
            if (verbose > 0) {
                System.err.println("Input may contain backslashed token separators");
            }
        }

        if (cl.hasOption("U")) {
            if (cl.hasOption("b")) {
                System.err.println("The -U and -b options are inconsistent");
                usage(18);
            }
            if (!cl.hasOption("r") && !cl.hasOption("f")) {
                System.err.println("The -U option only makes sense with either the -r or -f options");
                usage(73);
            }
            newFnameUnreported = cl.getOptionValue("U");
            try {
                unreportedStream = new PrintWriter(new FileWriter(newFnameUnreported));
            } catch (IOException e) {
                System.err.println("Cannot open '" + newFnameUnreported + "' for output");
                return 8;
            }
            if (verbose > 0) {
                System.err.println("Unreported records will be written to '" + newFnameUnreported + "'");
            }
        }

        if (cl.hasOption("R")) {
            if (cl.hasOption("b")) {
                System.err.println("The -R and -b options are inconsistent");
                usage(13);
            }
            if (!cl.hasOption("r") && !cl.hasOption("f")) {
                System.err.println("The -R option only makes sense with either the -r or -f options");
                usage(73);
            }
            newFnameReported = cl.getOptionValue("R");
            try {
                reportedStream = new PrintWriter(new FileWriter(newFnameReported));
            } catch (IOException e) {
                System.err.println("Cannot open reported stream '" + newFnameReported + "'");
                return 9;
            }
            if (verbose > 0) {
                System.err.println("Reported records will be written to '" + newFnameReported + "'");
            }
        }

        if (cl.hasOption("o")) {
            String o = cl.getOptionValue("o");
            char c = charNameToChar(o);
            if (c == '\0') {
                System.err.println("Unrecognised output token directive '" + o + "'");
                usage(1);
            }
            outputTokenDelimiter = c;
        }

        // Handle -t and -T options
        String[] tValues = cl.getOptionValues("t");
        String[] tFiles = cl.getOptionValues("T");
        if (tValues != null && tFiles != null) {
            if (tValues.length != tFiles.length) {
                System.err.println("There must be the same number of -t and -T options");
                usage(34);
            }
            for (int i = 0; i < tValues.length; i++) {
                try {
                    int t = Integer.parseInt(tValues[i]);
                    if (t < 0) {
                        throw new NumberFormatException();
                    }
                    PrintWriter pw = new PrintWriter(new FileWriter(tFiles[i]));
                    streamsForTokenCount.computeIfAbsent(t, k -> new ArrayList<>()).add(pw);
                } catch (NumberFormatException e) {
                    System.err.println("The -t option requires a whole positive number");
                    usage(5);
                } catch (IOException e) {
                    System.err.println("Cannot open stream for token count");
                    return 9;
                }
            }
        }

        if (cl.hasOption("w")) {
            writeReportedRecordsToCerr = true;
            if (verbose > 0) {
                System.err.println("Will echo reported records to stderr");
            }
        }

        String[] remainingArgs = cl.getArgs();
        if (remainingArgs.length == 0) {
            usage(1);
        }

        if (cl.hasOption("C")) {
            String c = cl.getOptionValue("C");
            try {
                streamForCount = new PrintWriter(new FileWriter(c));
                streamForCount.println("Line Tcount");
            } catch (IOException e) {
                System.err.println("Cannot open stream for tcount '" + c + "'");
                return 1;
            }
            if (verbose > 0) {
                System.err.println("Data on column counts written to '" + c + "'");
            }
        }

        int rc = 0;
        for (String fname : remainingArgs) {
            rc += processFile(fname);
        }

        // Cleanup
        if (unreportedStream != null) {
            unreportedStream.close();
        }
        if (reportedStream != null) {
            reportedStream.close();
        }
        if (streamForCount != null) {
            streamForCount.close();
        }
        for (List<PrintWriter> streams : streamsForTokenCount.values()) {
            for (PrintWriter pw : streams) {
                pw.close();
            }
        }

        if (reportNonRectangularFiles) {
            System.err.println(nonRectangularFilesFound + " non rectangular files found");
        }

        return 0;
    }

    private int processFile(String fname) {
        if (verbose > 0) {
            System.err.println(fname);
        }

        tokenCounts.clear();
        recordLengthSum = 0;
        recordLengthCount = 0;
        recordLengthMin = Integer.MAX_VALUE;
        recordLengthMax = Integer.MIN_VALUE;

        try (BufferedReader reader = new BufferedReader(new FileReader(fname))) {
            // Handle offset from EOF
            if (offsetFromEof > 0) {
                File file = new File(fname);
                long fileSize = file.length();
                if (fileSize < offsetFromEof) {
                    System.err.println("Requested offset from EOF " + offsetFromEof + " larger than file " + fileSize);
                    return 0;
                }
                // Skip to offset from EOF
                try (RandomAccessFile raf = new RandomAccessFile(fname, "r")) {
                    raf.seek(fileSize - offsetFromEof);
                    // Skip to next line
                    raf.readLine();
                    // Now read remaining lines
                    return processFromRandomAccess(raf, fname);
                }
            }

            return processReader(reader, fname);
        } catch (IOException e) {
            System.err.println("Cannot open '" + fname + "'");
            return 1;
        }
    }

    private int processFromRandomAccess(RandomAccessFile raf, String fname) throws IOException {
        int linesRead = 0;
        int prevTokenCount = -1;
        int tokensOnFirstRecord = 0;
        boolean rectangular = true;

        String buffer;
        while ((buffer = raf.readLine()) != null) {
            linesRead++;
            int result = processLine(buffer, linesRead, prevTokenCount, tokensOnFirstRecord, rectangular);
            if (result < 0) {
                nonRectangularFilesFound++;
                return 0;
            }
            if (linesRead == 1) {
                tokensOnFirstRecord = result;
            }
            if (prevTokenCount >= 0 && prevTokenCount != result) {
                rectangular = false;
            }
            prevTokenCount = result;

            if (recordsToProcess > 0 && linesRead > recordsToProcess) {
                break;
            }
        }

        if (!rectangular) {
            nonRectangularFilesFound++;
        }

        printResults(fname, linesRead, tokensOnFirstRecord);
        return 0;
    }

    private int processReader(BufferedReader reader, String fname) throws IOException {
        int linesRead = 0;
        int prevTokenCount = -1;
        int tokensOnFirstRecord = 0;
        boolean rectangular = true;

        String buffer;
        while ((buffer = reader.readLine()) != null) {
            linesRead++;
            int tokens = countTokens(buffer, linesRead);

            if (verbose > 2) {
                System.err.println("Record " + linesRead + " had " + tokens + " words and " + buffer.length() + " characters");
            }

            processToStreams(buffer, tokens);

            if (tokenLengthN > 0) {
                determinePerTokenLengths(buffer);
            }

            if (streamForCount != null) {
                streamForCount.println(linesRead + " " + tokens);
            }

            tokenCounts.merge(tokens, 1, Integer::sum);

            if (prevTokenCount < 0) {
                tokensOnFirstRecord = tokens;
            }

            boolean reported = false;

            if (prevTokenCount >= 0 && prevTokenCount != tokens) {
                if (abortOnDifferentTokenCount) {
                    System.err.println("Line " + linesRead + " has " + tokens + " tokens");
                    System.err.println("Previous line had " + prevTokenCount);
                    nonRectangularFilesFound++;
                    return 0;
                }

                rectangular = false;

                if (reportDifferentTokenCount) {
                    System.err.println("Token count mismatch line " + linesRead + ". " + tokens + " vs " + prevTokenCount);
                    reported = true;
                }
            }

            if (reportDifferentFromFirstRecord && tokens != tokensOnFirstRecord) {
                System.err.println("Token count mismatch, line " + linesRead + ". First record had " + tokensOnFirstRecord);
                reported = true;
            }

            prevTokenCount = tokens;

            recordLengthSum += buffer.length();
            recordLengthCount++;
            if (buffer.length() < recordLengthMin) {
                recordLengthMin = buffer.length();
            }
            if (buffer.length() > recordLengthMax) {
                recordLengthMax = buffer.length();
            }

            if (reported) {
                if (writeReportedRecordsToCerr) {
                    System.err.println(buffer);
                }
                if (reportedStream != null) {
                    reportedStream.println(buffer);
                }
            } else if (unreportedStream != null) {
                unreportedStream.println(buffer);
            }

            if (recordsToProcess > 0 && linesRead > recordsToProcess) {
                break;
            }
        }

        if (!rectangular) {
            nonRectangularFilesFound++;
        }

        printResults(fname, linesRead, tokensOnFirstRecord);
        return 0;
    }

    private int processLine(String buffer, int lineNo, int prevTokenCount, int tokensOnFirstRecord, boolean rectangular) {
        int tokens = countTokens(buffer, lineNo);

        if (verbose > 2) {
            System.err.println("Record " + lineNo + " had " + tokens + " words and " + buffer.length() + " characters");
        }

        processToStreams(buffer, tokens);

        if (tokenLengthN > 0) {
            determinePerTokenLengths(buffer);
        }

        if (streamForCount != null) {
            streamForCount.println(lineNo + " " + tokens);
        }

        tokenCounts.merge(tokens, 1, Integer::sum);

        boolean reported = false;

        if (prevTokenCount >= 0 && prevTokenCount != tokens) {
            if (abortOnDifferentTokenCount) {
                System.err.println("Line " + lineNo + " has " + tokens + " tokens");
                System.err.println("Previous line had " + prevTokenCount);
                return -1;
            }

            if (reportDifferentTokenCount) {
                System.err.println("Token count mismatch line " + lineNo + ". " + tokens + " vs " + prevTokenCount);
                reported = true;
            }
        }

        if (reportDifferentFromFirstRecord && tokens != tokensOnFirstRecord) {
            System.err.println("Token count mismatch, line " + lineNo + ". First record had " + tokensOnFirstRecord);
            reported = true;
        }

        recordLengthSum += buffer.length();
        recordLengthCount++;
        if (buffer.length() < recordLengthMin) {
            recordLengthMin = buffer.length();
        }
        if (buffer.length() > recordLengthMax) {
            recordLengthMax = buffer.length();
        }

        if (reported) {
            if (writeReportedRecordsToCerr) {
                System.err.println(buffer);
            }
            if (reportedStream != null) {
                reportedStream.println(buffer);
            }
        } else if (unreportedStream != null) {
            unreportedStream.println(buffer);
        }

        return tokens;
    }

    private int countTokens(String buffer, int lineNo) {
        if (consecutiveDelimitersMeanEmptyWords) {
            return IWTokenizer.countWordsSingleDelimiter(buffer, tokenDelimiter);
        } else if (dataIsQuotedTokens) {
            return IWTokenizer.countTokensInQuotedString(buffer, tokenDelimiter, lineNo);
        } else if (containsBackslashedSeparators) {
            return IWTokenizer.countTokensWithBackslashedSeparator(buffer, tokenDelimiter);
        } else {
            return IWTokenizer.countWords(buffer, tokenDelimiter);
        }
    }

    private void processToStreams(String buffer, int tokens) {
        List<PrintWriter> streams = streamsForTokenCount.get(tokens);
        if (streams != null) {
            for (PrintWriter pw : streams) {
                if (tokenDelimiter == outputTokenDelimiter) {
                    pw.println(buffer);
                } else {
                    writeTranslateToOutputDelimiter(buffer, pw);
                }
            }
        }
    }

    private void writeTranslateToOutputDelimiter(String buffer, PrintWriter pw) {
        if (buffer.isEmpty()) {
            pw.println();
            return;
        }

        StringBuilder tmp = new StringBuilder(buffer);

        if (!dataIsQuotedTokens) {
            for (int i = 0; i < tmp.length(); i++) {
                if (tmp.charAt(i) == tokenDelimiter) {
                    tmp.setCharAt(i, outputTokenDelimiter);
                }
            }
            pw.println(tmp);
            return;
        }

        // Handle quoted text
        char dquote = '"';
        boolean inQuote = tmp.charAt(0) == dquote;

        for (int i = 1; i < tmp.length(); i++) {
            if (tmp.charAt(i) == dquote) {
                inQuote = !inQuote;
            } else if (inQuote) {
                // Inside quote, don't change
            } else if (tmp.charAt(i) == tokenDelimiter) {
                tmp.setCharAt(i, outputTokenDelimiter);
            }
        }

        pw.println(tmp);
    }

    private void determinePerTokenLengths(String buffer) {
        IWTokenizer tokenizer = new IWTokenizer(buffer);
        tokenizer.setSeparator(tokenDelimiter);
        if (consecutiveDelimitersMeanEmptyWords) {
            tokenizer.setEmptyFieldsValid(true);
        }

        int col = 0;
        String token;
        while ((token = tokenizer.nextToken()) != null && col < tokenLengthN) {
            int len = token.length();
            accTokenLengthSum[col] += len;
            accTokenLengthCount[col]++;
            if (len < accTokenLengthMin[col]) {
                accTokenLengthMin[col] = len;
            }
            if (len > accTokenLengthMax[col]) {
                accTokenLengthMax[col] = len;
            }
            if (len == 0) {
                zeroLength[col]++;
            }
            col++;
        }
    }

    private boolean headerRecordHasOnlyDifferentTokenCount(int tokensOnFirstRecord) {
        List<Integer> nonZeroTokenCounts = new ArrayList<>();

        for (Map.Entry<Integer, Integer> entry : tokenCounts.entrySet()) {
            int tokenCount = entry.getKey();
            int count = entry.getValue();

            if (count == 0) {
                continue;
            }

            nonZeroTokenCounts.add(tokenCount);

            if (nonZeroTokenCounts.size() == 1) {
                if (count != 1) {
                    return false;
                }
                if (tokensOnFirstRecord != tokenCount) {
                    return false;
                }
            } else if (nonZeroTokenCounts.size() > 2) {
                return false;
            }
        }

        return nonZeroTokenCounts.size() == 2;
    }

    private void printResults(String fname, int linesRead, int tokensOnFirstRecord) {
        boolean looksLikeR = headerRecordHasOnlyDifferentTokenCount(tokensOnFirstRecord);

        for (Map.Entry<Integer, Integer> entry : tokenCounts.entrySet()) {
            int tokenCount = entry.getKey();
            int count = entry.getValue();

            if (count == 0) {
                continue;
            }

            System.err.print(count + " records had " + tokenCount + " tokens");
            if (tokenCount == tokensOnFirstRecord && looksLikeR) {
                System.err.print(" HEADER");
            }
            System.err.println();
        }

        System.err.print(linesRead + " records read from '" + fname + "'");
        if (verbose > 0 && recordLengthCount > 0) {
            System.err.print(" records between " + recordLengthMin + " and " + recordLengthMax);
            if (recordLengthCount > 1) {
                System.err.print(" ave " + (recordLengthSum / recordLengthCount));
            }
        }
        System.err.println();
    }
}
