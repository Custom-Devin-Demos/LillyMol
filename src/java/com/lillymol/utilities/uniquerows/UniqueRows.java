package com.lillymol.utilities.uniquerows;

import com.lillymol.utilities.tokenizer.IWTokenizer;
import org.apache.commons.cli.*;

import java.io.*;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Java port of unique_rows utility from C++.
 * Identifies unique rows in a tabular file using hash-based duplicate detection.
 * Does not require pre-sorted input.
 */
public class UniqueRows {
    private static final String PROG_NAME = "unique_rows";

    private int verbose = 0;
    private Pattern columnRx = null;
    private boolean stripLeadingZeros = false;
    private boolean ignoreCase = false;
    private int showCounts = 0;
    private char truncateAt = '\0';
    private boolean doWrite = true;
    private int numberInstancesToAllow = 1;
    private char tokenSeparator = ' ';
    private boolean processAllColumns = false;
    private boolean sortDashOOutput = false;
    private double probabilityRejectDuplicate = 1.0;
    private boolean isDescriptorFile = false;
    private Random random = new Random();
    private boolean inputIsQuotedTokens = false;
    private List<String> descriptorsToProcess = new ArrayList<>();
    private int headerRecordsToSkip = 0;
    private Pattern textSubset = null;
    private boolean warnZeroLengthComparisons = true;

    private Set<Integer> columnsToProcess = new HashSet<>();
    private List<Integer> listOfColumnNumbers = new ArrayList<>();
    private boolean negativeColumnNumbersPresent = false;
    private Set<Integer> columnsToIgnore = new HashSet<>();
    private int highestColumnNumberToCheck = 0;

    private Set<String> previouslySeen = new HashSet<>();
    private Map<String, Integer> timesSeen = new LinkedHashMap<>();

    private long linesRead = 0;
    private long duplicateLinesFound = 0;
    private long linesWritten = 0;

    private PrintWriter streamForDuplicateLines = null;

    public static void main(String[] args) {
        UniqueRows uniqueRows = new UniqueRows();
        int rc = uniqueRows.run(args);
        System.exit(rc);
    }

    private void usage(int rc) {
        System.err.println("Identifies the unique rows in a tabular file");
        System.err.println(" -c <col>       only consider column(s) <col>");
        System.err.println(" -x <col>       consider all column(s) except <col>");
        System.err.println(" -P <fname>     read a file of identifiers to be considered previously seen");
        System.err.println(" -D <file>      file for duplicate records - by default duplicate records are discarded");
        System.err.println(" -o             display counts of how many times each identifier encountered");
        System.err.println(" -O <fname>     write counts and times each identifier found to <fname>");
        System.err.println(" -s             sort output from both -o and -O. Simplified output too, just token and count");
        System.err.println(" -z             remove leading 0's from comparisons");
        System.err.println(" -n             no output, just collect statistics");
        System.err.println(" -nc            ignore case during comparisons");
        System.err.println(" -r <number>    number of instances of each unique item to write (default 1)");
        System.err.println(" -p <prob>      discard duplicate records with probability <prob>");
        System.err.println(" -trunc <char>  truncate fields at first <char> - useful for truncating decimals");
        System.err.println(" -tab,-csv      deal with differently formatted files");
        System.err.println(" -i <...>       input column separator - note that names are recognised '-i tab'. Default 'space'.");
        System.err.println(" -nwz           No Warnings about Zero length text comparisons");
        System.err.println(" -subset        regexp specifying which part of the column to consider");
        System.err.println(" -h <n>         first <n> records in file are header records");
        System.err.println(" -j             treat as descriptor file - same as -h 1");
        System.err.println(" -v             verbose output");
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
        options.addOption("c", true, "column(s) to consider");
        options.addOption("x", true, "column(s) to exclude");
        options.addOption("P", true, "file of previously seen identifiers");
        options.addOption("D", true, "file for duplicate records");
        options.addOption("o", false, "display counts");
        options.addOption("O", true, "write counts to file");
        options.addOption("s", false, "sort output");
        options.addOption("z", false, "remove leading zeros");
        options.addOption("n", false, "no output");
        options.addOption(Option.builder("nc").hasArg(false).desc("ignore case").build());
        options.addOption("r", true, "number of instances to allow");
        options.addOption("p", true, "probability to reject duplicate");
        options.addOption(Option.builder("trunc").hasArg(true).desc("truncate at char").build());
        options.addOption(Option.builder("tab").hasArg(false).desc("tab separated").build());
        options.addOption(Option.builder("csv").hasArg(false).desc("comma separated").build());
        options.addOption(Option.builder("comma").hasArg(false).desc("comma separated").build());
        options.addOption(Option.builder("vbar").hasArg(false).desc("pipe separated").build());
        options.addOption("i", true, "input separator");
        options.addOption(Option.builder("nwz").hasArg(false).desc("no warnings about zero length").build());
        options.addOption(Option.builder("subset").hasArg(true).desc("regexp for subset").build());
        options.addOption("h", true, "header records to skip");
        options.addOption("j", false, "treat as descriptor file");
        options.addOption("R", true, "column regexp");
        options.addOption("d", true, "descriptor name");
        options.addOption("q", false, "quoted tokens");
        options.addOption("v", false, "verbose output");
        options.addOption(Option.builder("help").hasArg(false).desc("show help").build());

        CommandLineParser parser = new DefaultParser();
        CommandLine cl;

        try {
            cl = parser.parse(options, args);
        } catch (ParseException e) {
            System.err.println("Unrecognised options encountered");
            usage(1);
            return 1;
        }

        if (cl.hasOption("help")) {
            usage(0);
        }

        verbose = cl.hasOption("v") ? 1 : 0;

        if (cl.hasOption("z")) {
            stripLeadingZeros = true;
            if (verbose > 0) {
                System.err.println("Leading zero's removed during comparisons");
            }
        }

        if (cl.hasOption("n")) {
            doWrite = false;
            if (verbose > 0) {
                System.err.println("Normal output suppressed");
            }
        }

        int specifications = (cl.hasOption("c") ? 1 : 0) + (cl.hasOption("x") ? 1 : 0) +
                (cl.hasOption("R") ? 1 : 0) + (cl.hasOption("d") ? 1 : 0);

        if (specifications == 0) {
            columnsToProcess.add(0);
        } else if (specifications != 1) {
            System.err.println("Must have just one of -c, -d, -x or -R options");
            usage(5);
        }

        if (cl.hasOption("trunc")) {
            String t = cl.getOptionValue("trunc");
            if (t.length() > 1) {
                System.err.println("Sorry, the truncate value can be just a single character '" + t + "' not valid");
                usage(4);
            }
            if (t.charAt(0) == ' ') {
                System.err.println("Sorry, cannot truncate at space");
                return 4;
            }
            truncateAt = t.charAt(0);
            if (verbose > 0) {
                System.err.println("Will truncate at first '" + truncateAt + "' in each identifier");
            }
        }

        if (cl.hasOption("nc")) {
            ignoreCase = true;
            if (verbose > 0) {
                System.err.println("Will ignore case when comparing records");
            }
        }

        if (cl.hasOption("j")) {
            isDescriptorFile = true;
            if (verbose > 0) {
                System.err.println("Will treat as a descriptor file");
            }
        }

        if (cl.hasOption("h")) {
            try {
                headerRecordsToSkip = Integer.parseInt(cl.getOptionValue("h"));
                if (headerRecordsToSkip < 0) {
                    throw new NumberFormatException();
                }
            } catch (NumberFormatException e) {
                System.err.println("The number of header records to skip (-h) option must be a whole +ve number");
                usage(1);
            }
            if (verbose > 0) {
                System.err.println("Will skip the first " + headerRecordsToSkip + " header records");
            }
        }

        if (cl.hasOption("c")) {
            String[] cValues = cl.getOptionValues("c");
            for (String cs : cValues) {
                if (!fetchColumns(cs, listOfColumnNumbers)) {
                    return 4;
                }
            }

            if (!negativeColumnNumbersPresent && !processAllColumns) {
                for (int c : listOfColumnNumbers) {
                    columnsToProcess.add(c);
                    if (c > highestColumnNumberToCheck) {
                        highestColumnNumberToCheck = c;
                    }
                }
            }

            if (verbose > 2) {
                for (int c : columnsToProcess) {
                    System.err.println("Will examine column " + c);
                }
            }
        } else if (cl.hasOption("x")) {
            String[] xValues = cl.getOptionValues("x");
            List<Integer> tmp = new ArrayList<>();
            for (String xs : xValues) {
                if (!fetchColumns(xs, tmp)) {
                    return 4;
                }
            }
            for (int c : tmp) {
                columnsToIgnore.add(c);
            }
        } else if (cl.hasOption("R")) {
            String r = cl.getOptionValue("R");
            try {
                columnRx = Pattern.compile(r);
            } catch (Exception e) {
                System.err.println("Invalid column regexp '" + r + "'");
                return 6;
            }
            if (verbose > 0) {
                System.err.println("Will check columns that match '" + columnRx.pattern() + "'");
            }
        } else if (cl.hasOption("d")) {
            String[] dValues = cl.getOptionValues("d");
            for (String s : dValues) {
                descriptorsToProcess.add(s);
            }
            isDescriptorFile = true;
        }

        if (cl.hasOption("csv") || cl.hasOption("comma")) {
            tokenSeparator = ',';
            if (verbose > 0) {
                System.err.println("Will treat as comma separated");
            }
        } else if (cl.hasOption("tab")) {
            tokenSeparator = '\t';
            if (verbose > 0) {
                System.err.println("Will treat as tab separated");
            }
        } else if (cl.hasOption("vbar")) {
            tokenSeparator = '|';
            if (verbose > 0) {
                System.err.println("Input fields separated by | characters");
            }
        } else if (cl.hasOption("i")) {
            String t = cl.getOptionValue("i");
            char c = charNameToChar(t);
            if (c == '\0') {
                System.err.println("Unrecognised input token separator '" + t + "'");
                return 1;
            }
            tokenSeparator = c;
        }

        if (cl.hasOption("o")) {
            showCounts = 1;
            if (verbose > 0) {
                System.err.println("Will display counts of how many times each identifier seen");
            }
        }

        if (cl.hasOption("s")) {
            sortDashOOutput = true;
            if (verbose > 0) {
                System.err.println("Summary statistics of frequencies will be sorted");
            }
            if (showCounts == 0) {
                showCounts = 1;
            }
        }

        String countFname = null;
        if (cl.hasOption("O")) {
            countFname = cl.getOptionValue("O");
            if (verbose > 0) {
                System.err.println("Count data written to '" + countFname + "'");
            }
            showCounts = 1;
        }

        if (!doWrite && showCounts == 0 && verbose == 0 && !cl.hasOption("D")) {
            System.err.println("Will there be any output???");
        }

        if (cl.hasOption("r")) {
            try {
                numberInstancesToAllow = Integer.parseInt(cl.getOptionValue("r"));
            } catch (NumberFormatException e) {
                System.err.println("Invalid -r value");
                usage(1);
            }
            if (verbose > 0) {
                System.err.println("Will allow at most " + numberInstancesToAllow + " instances of each unique item");
            }
        }

        if (cl.hasOption("p")) {
            try {
                probabilityRejectDuplicate = Double.parseDouble(cl.getOptionValue("p"));
                if (probabilityRejectDuplicate <= 0.0 || probabilityRejectDuplicate > 1.0) {
                    throw new NumberFormatException();
                }
            } catch (NumberFormatException e) {
                System.err.println("The probability of rejecting a duplicate record (-p) must be a valid fraction");
                usage(1);
            }
            if (verbose > 0) {
                System.err.println("Duplicate records rejected with probability " + probabilityRejectDuplicate);
            }
        }

        if (cl.hasOption("P")) {
            String p = cl.getOptionValue("P");
            if (!readPreviouslyFoundIdentifiers(p)) {
                System.err.println("Cannot read previously encountered identifiers file '" + p + "'");
                return 2;
            }
            if (verbose > 0) {
                System.err.println("Read " + previouslySeen.size() + " previously seen identifiers from '" + p + "'");
            }
        }

        if (cl.hasOption("q")) {
            inputIsQuotedTokens = true;
            if (verbose > 0) {
                System.err.println("Input is quoted tokens");
            }
        }

        if (cl.hasOption("nwz")) {
            warnZeroLengthComparisons = false;
            if (verbose > 0) {
                System.err.println("Will not report occurrences of zero length comparisons");
            }
        }

        String[] remainingArgs = cl.getArgs();
        if (remainingArgs.length == 0) {
            System.err.println("Insufficient arguments");
            usage(2);
        }

        if (cl.hasOption("D")) {
            String d = cl.getOptionValue("D");
            try {
                streamForDuplicateLines = new PrintWriter(new FileWriter(d));
            } catch (IOException e) {
                System.err.println("Cannot open stream for duplicates '" + d + "'");
                return 0;
            }
            if (verbose > 0) {
                System.err.println("Duplicates written to '" + d + "'");
            }
        }

        if (cl.hasOption("subset")) {
            String r = cl.getOptionValue("subset");
            try {
                textSubset = Pattern.compile(r);
            } catch (Exception e) {
                System.err.println("Invalid text subset regexp '" + r + "'");
                return 6;
            }
            if (verbose > 0) {
                System.err.println("Only the parts of a column that match " + textSubset.pattern() + " will be considered for uniqueness");
            }
        }

        PrintWriter output = new PrintWriter(new BufferedWriter(new OutputStreamWriter(System.out)));

        int rc = 0;
        for (int i = 0; i < remainingArgs.length; i++) {
            if (verbose > 0) {
                System.err.print("Begin processing '" + remainingArgs[i] + "'");
                if (previouslySeen.size() > 0) {
                    System.err.print(", found " + previouslySeen.size() + " unique items");
                }
                System.err.println();
            }

            if (!processFile(remainingArgs[i], output)) {
                rc = i + 1;
                break;
            }
        }

        output.flush();

        if (verbose > 0) {
            System.err.println("Read " + linesRead + ", " + duplicateLinesFound + " duplicates, wrote " + linesWritten);
            System.err.println(previouslySeen.size() + " unique items");
        }

        if (showCounts > 0) {
            if (timesSeen.isEmpty()) {
                System.err.println("No count data");
            } else if (countFname != null) {
                try (PrintWriter ofile = new PrintWriter(new FileWriter(countFname))) {
                    writeCountData(ofile);
                } catch (IOException e) {
                    System.err.println("Cannot open count data file '" + countFname + "'");
                    return 2;
                }
            } else {
                writeCountData(new PrintWriter(System.err, true));
            }
        }

        if (streamForDuplicateLines != null) {
            streamForDuplicateLines.close();
        }

        return rc;
    }

    private boolean fetchColumns(String cs, List<Integer> col) {
        if ("all".equals(cs)) {
            processAllColumns = true;
            return true;
        }

        // Check for range (e.g., "1-5")
        if (cs.indexOf('-') > 0) {
            return extractColumnRange(cs, col);
        }

        // Check for comma-separated (e.g., "1,2,3")
        if (cs.contains(",")) {
            return extractCommaSeparatedColumns(cs, col);
        }

        // Single column number
        try {
            int c = Integer.parseInt(cs);
            if (c > 0) {
                col.add(c - 1);  // Convert to 0-indexed
            } else {
                col.add(c);  // Negative column numbers
                negativeColumnNumbersPresent = true;
            }
            return true;
        } catch (NumberFormatException e) {
            System.err.println("Invalid column specification '" + cs + "'");
            return false;
        }
    }

    private boolean extractColumnRange(String cs, List<Integer> col) {
        int dashPos = cs.indexOf('-');
        if (dashPos <= 0) {
            return false;
        }

        String s1 = cs.substring(0, dashPos);
        String s2 = cs.substring(dashPos + 1);

        try {
            int c1 = Integer.parseInt(s1);
            int c2 = Integer.parseInt(s2);

            if (c1 < 1 || c2 < c1) {
                System.err.println("Invalid column range '" + cs + "'");
                return false;
            }

            for (int i = c1; i <= c2; i++) {
                col.add(i - 1);  // Convert to 0-indexed
            }
            return true;
        } catch (NumberFormatException e) {
            System.err.println("Invalid column range '" + cs + "'");
            return false;
        }
    }

    private boolean extractCommaSeparatedColumns(String cs, List<Integer> col) {
        String[] parts = cs.split(",");
        for (String part : parts) {
            try {
                int c = Integer.parseInt(part.trim());
                if (c < 1) {
                    System.err.println("Invalid column number '" + part + "'");
                    return false;
                }
                col.add(c - 1);  // Convert to 0-indexed
            } catch (NumberFormatException e) {
                System.err.println("Invalid column number '" + part + "'");
                return false;
            }
        }
        return true;
    }

    private boolean readPreviouslyFoundIdentifiers(String fname) {
        try (BufferedReader reader = new BufferedReader(new FileReader(fname))) {
            String line;
            while ((line = reader.readLine()) != null) {
                // Truncate at first space - hard coded to be first column
                int spacePos = line.indexOf(' ');
                if (spacePos >= 0) {
                    line = line.substring(0, spacePos);
                }
                previouslySeen.add(line);
            }
            return true;
        } catch (IOException e) {
            System.err.println("Cannot open previously seen identifier file '" + fname + "'");
            return false;
        }
    }

    private boolean processFile(String fname, PrintWriter output) {
        try (BufferedReader reader = new BufferedReader(new FileReader(fname))) {
            // Skip header records
            for (int i = 0; i < headerRecordsToSkip; i++) {
                String line = reader.readLine();
                if (line == null) {
                    System.err.println("Cannot read header record " + i);
                    return false;
                }
            }

            String buffer;
            while ((buffer = reader.readLine()) != null) {
                if (linesRead == 0 && !descriptorsToProcess.isEmpty()) {
                    if (!determineColumnsToProcess(buffer)) {
                        System.err.println("Cannot discern columns to process '" + buffer + "'");
                        return false;
                    }
                }

                linesRead++;

                if (!processLine(buffer, (int) linesRead, output)) {
                    return false;
                }
            }

            return true;
        } catch (IOException e) {
            System.err.println("Cannot open '" + fname + "'");
            return false;
        }
    }

    private boolean determineColumnsToProcess(String buffer) {
        boolean[] dfound = new boolean[descriptorsToProcess.size()];

        IWTokenizer tokenizer = new IWTokenizer(buffer);
        tokenizer.setSeparator(tokenSeparator);
        if (tokenSeparator != ' ') {
            tokenizer.setEmptyFieldsValid(true);
        }
        if (inputIsQuotedTokens) {
            tokenizer.setQuotedTokens(true);
        }

        int col = 0;
        String token;
        while ((token = tokenizer.nextToken()) != null) {
            for (int j = 0; j < descriptorsToProcess.size(); j++) {
                if (token.equals(descriptorsToProcess.get(j))) {
                    columnsToProcess.add(col);
                    dfound[j] = true;

                    if (col > highestColumnNumberToCheck) {
                        highestColumnNumberToCheck = col;
                    }

                    if (verbose > 0) {
                        System.err.println("Descriptor '" + descriptorsToProcess.get(j) + "' found in column " + (col + 1));
                    }
                    break;
                }
            }
            col++;
        }

        for (int i = 0; i < descriptorsToProcess.size(); i++) {
            if (!dfound[i]) {
                System.err.println("No match for descriptor '" + descriptorsToProcess.get(i) + "'");
                return false;
            }
        }

        return true;
    }

    private boolean processLine(String buffer, int recordNumber, PrintWriter output) {
        StringBuilder comparisonText = new StringBuilder();

        Set<Integer> myColumnsToProcess = new HashSet<>();

        if (negativeColumnNumbersPresent) {
            int ncol = countTokens(buffer);
            for (int c : listOfColumnNumbers) {
                if (c >= 0) {
                    myColumnsToProcess.add(c);
                } else {
                    if (c + ncol < 0) {
                        System.err.println("Record has only " + ncol + " columns, cannot fetch column " + c);
                        return false;
                    }
                    myColumnsToProcess.add(c + ncol);
                }
            }
            highestColumnNumberToCheck = Collections.max(myColumnsToProcess);
        }

        IWTokenizer tokenizer = new IWTokenizer(buffer);
        tokenizer.setSeparator(tokenSeparator);
        if (tokenSeparator != ' ') {
            tokenizer.setEmptyFieldsValid(true);
        }
        if (inputIsQuotedTokens) {
            tokenizer.setQuotedTokens(true);
        }

        if (processAllColumns) {
            comparisonText.append(buffer);
        } else {
            int col = 0;
            String token;
            while ((token = tokenizer.nextToken()) != null) {
                boolean appendToken = false;

                if (columnRx != null) {
                    Matcher m = columnRx.matcher(token);
                    if (m.find()) {
                        appendToken = true;
                    }
                } else if (negativeColumnNumbersPresent) {
                    if (myColumnsToProcess.contains(col)) {
                        appendToken = true;
                    }
                } else if (!columnsToProcess.isEmpty()) {
                    if (columnsToProcess.contains(col)) {
                        appendToken = true;
                    }
                } else if (!columnsToIgnore.contains(col)) {
                    appendToken = true;
                }

                if (appendToken) {
                    if (stripLeadingZeros) {
                        token = stripLeadingZerosFromString(token);
                    }

                    if (comparisonText.length() > 0) {
                        comparisonText.append(' ');
                    }
                    comparisonText.append(token);
                }

                if (highestColumnNumberToCheck > 0 && col >= highestColumnNumberToCheck) {
                    break;
                }
                col++;
            }
        }

        if (comparisonText.length() == 0) {
            if (warnZeroLengthComparisons) {
                System.err.println("Warning, zero length comparison text");
            }
            return true;
        }

        String comparison = comparisonText.toString();

        if (ignoreCase) {
            comparison = comparison.toLowerCase();
        }

        if (truncateAt != '\0') {
            if (comparison.charAt(0) == truncateAt) {
                System.err.println("Cannot truncate '" + comparison + "' at first '" + truncateAt + "'");
            } else {
                int pos = comparison.indexOf(truncateAt);
                if (pos >= 0) {
                    comparison = comparison.substring(0, pos);
                }
            }
        }

        if (textSubset != null) {
            Matcher m = textSubset.matcher(comparison);
            if (!m.matches() || m.groupCount() < 1) {
                System.err.println("TruncateToSubset:no match to " + textSubset.pattern() + " in '" + comparison + "'");
                return false;
            }
            comparison = m.group(1);
        }

        if (showCounts > 0) {
            if (!(recordNumber == 1 && isDescriptorFile)) {
                timesSeen.merge(comparison, 1, Integer::sum);
            }
        }

        if (!previouslySeen.contains(comparison)) {
            // Definitely not a duplicate
            if (!(recordNumber == 1 && isDescriptorFile)) {
                previouslySeen.add(comparison);
                if (numberInstancesToAllow > 1) {
                    timesSeen.put(comparison, 1);
                }
            }
        } else if (numberInstancesToAllow > 1 &&
                (timesSeen.getOrDefault(comparison, 0) + showCounts) < numberInstancesToAllow) {
            // Not considered a duplicate yet
            if (showCounts == 0) {
                timesSeen.merge(comparison, 1, Integer::sum);
            }
        } else if (probabilityRejectDuplicate < 1.0 &&
                random.nextDouble() < probabilityRejectDuplicate) {
            if (showCounts == 0) {
                timesSeen.merge(comparison, 1, Integer::sum);
            }
        } else {
            // Treated as a duplicate
            duplicateLinesFound++;

            if (streamForDuplicateLines != null) {
                streamForDuplicateLines.println(buffer);
                return true;
            }

            if (verbose > 2) {
                System.err.println("Duplicate: '" + buffer + "'");
            }

            return true;
        }

        if (doWrite) {
            output.println(buffer);
            linesWritten++;
        }

        return true;
    }

    private int countTokens(String buffer) {
        if (tokenSeparator == ' ') {
            return IWTokenizer.countWords(buffer, tokenSeparator);
        } else {
            return IWTokenizer.countWordsSingleDelimiter(buffer, tokenSeparator);
        }
    }

    private String stripLeadingZerosFromString(String s) {
        int i = 0;
        while (i < s.length() - 1 && s.charAt(i) == '0') {
            i++;
        }
        return s.substring(i);
    }

    private void writeCountData(PrintWriter os) {
        if (sortDashOOutput) {
            writeCountDataSorted(os);
            return;
        }

        int minCount = Integer.MAX_VALUE;
        int maxCount = Integer.MIN_VALUE;
        long sum = 0;

        for (Map.Entry<String, Integer> entry : timesSeen.entrySet()) {
            int c = entry.getValue();

            if (c >= showCounts) {
                os.println(entry.getKey() + " seen " + c + " times");
            }

            if (verbose > 0) {
                if (c < minCount) minCount = c;
                if (c > maxCount) maxCount = c;
                sum += c;
            }
        }

        if (verbose > 0 && !timesSeen.isEmpty()) {
            System.err.println("Items seen between " + minCount + " and " + maxCount +
                    " times, ave " + ((float) sum / timesSeen.size()));
        }
    }

    private void writeCountDataSorted(PrintWriter os) {
        List<Map.Entry<String, Integer>> entries = new ArrayList<>(timesSeen.entrySet());

        // Sort by count descending, then by string length, then by string value
        entries.sort((e1, e2) -> {
            int cmp = Integer.compare(e2.getValue(), e1.getValue());
            if (cmp != 0) return cmp;
            cmp = Integer.compare(e2.getKey().length(), e1.getKey().length());
            if (cmp != 0) return cmp;
            return e1.getKey().compareTo(e2.getKey());
        });

        int minCount = Integer.MAX_VALUE;
        int maxCount = Integer.MIN_VALUE;
        long sum = 0;

        for (Map.Entry<String, Integer> entry : entries) {
            os.println(entry.getKey() + " " + entry.getValue());

            if (verbose > 0) {
                int c = entry.getValue();
                if (c < minCount) minCount = c;
                if (c > maxCount) maxCount = c;
                sum += c;
            }
        }

        if (verbose > 0 && !entries.isEmpty()) {
            System.err.println("Items seen between " + minCount + " and " + maxCount +
                    " times, ave " + ((float) sum / entries.size()));
        }
    }
}
