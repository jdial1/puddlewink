package app.puddlewink;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Closed captions from an SRT or WebVTT file. */
final class Captions {
    private static final Pattern TIME = Pattern.compile(
            "(?:(\\d+):)?(\\d{1,2}):(\\d{2})[.,](\\d{3})\\s*-->\\s*(?:(\\d+):)?(\\d{1,2}):(\\d{2})[.,](\\d{3}).*");

    private final List<long[]> times = new ArrayList<>();
    private final List<String> texts = new ArrayList<>();

    Captions(String file) {
        String[] lines = file.replace("\uFEFF", "").split("\r\n|\r|\n");
        for (int i = 0; i < lines.length; i++) {
            Matcher m = TIME.matcher(lines[i].trim());
            if (!m.matches()) continue;
            StringBuilder text = new StringBuilder();
            while (i + 1 < lines.length && !lines[i + 1].trim().isEmpty()) {
                if (text.length() > 0) text.append('\n');
                text.append(plain(lines[++i]));
            }
            times.add(new long[] {ms(m, 1), ms(m, 5)});
            texts.add(text.toString());
        }
    }

    private static long ms(Matcher m, int g) {
        long hours = m.group(g) == null ? 0 : Long.parseLong(m.group(g));
        return ((hours * 60 + Long.parseLong(m.group(g + 1))) * 60 + Long.parseLong(m.group(g + 2))) * 1000
                + Long.parseLong(m.group(g + 3));
    }

    private static String plain(String s) {
        return s.replaceAll("<[^>]*>|\\{\\\\[^}]*\\}", "").replace("&lt;", "<").replace("&gt;", ">")
                .replace("&nbsp;", " ").replace("&amp;", "&").trim();
    }

    int size() {
        return texts.size();
    }

    /** The text at a time, or an empty string. */
    String at(long ms) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < times.size(); i++) {
            if (ms < times.get(i)[0] || ms >= times.get(i)[1]) continue;
            if (out.length() > 0) out.append('\n');
            out.append(texts.get(i));
        }
        return out.toString();
    }
}
