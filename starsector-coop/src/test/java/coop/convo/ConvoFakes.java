package coop.convo;

import coop.convo.CoopConvoView.Opt;
import coop.convo.CoopConvoView.Para;
import coop.convo.CoopConvoView.Person;
import coop.net.CoopMessages;

import java.util.ArrayList;
import java.util.List;

/** Fakes for the Listen in tests: recording outs, a fake game per side and a two-sided wire. */
final class ConvoFakes {

    private ConvoFakes() {
    }

    static Para p(String text) {
        return new Para(text, -1);
    }

    static Opt o(String text) {
        return new Opt(text, true);
    }

    static Opt off(String text) {
        return new Opt(text, false);
    }

    static Person priest() {
        return new Person("Ludd's Priest", "citizen", "priest", "luddic_church", "graphics/portraits/priest.png",
                "Citizen", "Priest");
    }

    static CoopConvoSpeaker.Snapshot snap(Object identity, String title, List<Para> paras, List<Opt> options) {
        return new CoopConvoSpeaker.Snapshot(identity, title, "", "jangala", null, paras, options);
    }

    static CoopConvoSpeaker.Snapshot snap(Object identity, String title, String screen, Person person,
                                          List<Para> paras, List<Opt> options) {
        return new CoopConvoSpeaker.Snapshot(identity, title, screen, "jangala", person, paras, options);
    }

    static List<Para> paras(String... texts) {
        List<Para> out = new ArrayList<>();
        for (String text : texts) {
            out.add(p(text));
        }
        return out;
    }

    static List<Opt> opts(String... texts) {
        List<Opt> out = new ArrayList<>();
        for (String text : texts) {
            out.add(o(text));
        }
        return out;
    }

    /** What a speaker did. */
    static final class SpeakerOut implements CoopConvoSpeaker.Out {
        final List<CoopConvoView> views = new ArrayList<>();
        final List<String> notices = new ArrayList<>();
        final List<String> flashes = new ArrayList<>();
        boolean flashWorks = true;

        @Override
        public void sendView(String body) {
            CoopConvoView view = CoopConvoView.decode(body);
            if (view == null) {
                throw new AssertionError("speaker sent an unreadable view: " + body);
            }
            views.add(view);
        }

        @Override
        public void notice(String line) {
            notices.add(line);
        }

        @Override
        public boolean flashOption(int index, String text) {
            flashes.add(index + ":" + text);
            return flashWorks;
        }

        CoopConvoView last() {
            return views.isEmpty() ? null : views.get(views.size() - 1);
        }
    }

    /** What a listener did. */
    static final class ListenerOut implements CoopConvoListener.Out {
        final List<CoopConvoView.Listen> listens = new ArrayList<>();
        final List<CoopConvoView.Suggest> suggests = new ArrayList<>();
        final List<String> notices = new ArrayList<>();
        final List<String> feeds = new ArrayList<>();
        final List<String> closes = new ArrayList<>();
        int opens;
        boolean free = true;

        @Override
        public void sendListen(String body) {
            listens.add(CoopConvoView.decodeListen(body));
        }

        @Override
        public void sendSuggest(String body) {
            suggests.add(CoopConvoView.decodeSuggest(body));
        }

        @Override
        public void notice(String line) {
            notices.add(line);
        }

        @Override
        public void feed(String line) {
            feeds.add(line);
        }

        @Override
        public void openMirror() {
            opens++;
        }

        @Override
        public void closeMirror(String why) {
            closes.add(why);
        }

        @Override
        public boolean localFree() {
            return free;
        }
    }

    /** One side's wire: what it sent, in order. */
    static final class Link implements CoopConvo.Link {
        record Sent(CoopMessages.Type type, String body) {
        }

        final List<Sent> outbox = new ArrayList<>();
        final List<Sent> sentLog = new ArrayList<>();
        boolean live = true;
        String partner;

        Link(String partner) {
            this.partner = partner;
        }

        @Override
        public boolean live() {
            return live;
        }

        @Override
        public void send(CoopMessages.Type type, String body) {
            Sent sent = new Sent(type, body);
            outbox.add(sent);
            sentLog.add(sent);
        }

        @Override
        public String partnerName() {
            return partner;
        }

        long count(CoopMessages.Type type) {
            return sentLog.stream().filter(s -> s.type() == type).count();
        }
    }

    /** One side's game: its open dialog, whether it is free, and what was shown. */
    static final class Engine implements CoopConvo.Engine {
        boolean policy = true;
        boolean free = true;
        CoopConvoSpeaker.Snapshot dialog;
        final List<String> notices = new ArrayList<>();
        final List<String> feeds = new ArrayList<>();
        final List<String> flashes = new ArrayList<>();
        final List<String> closes = new ArrayList<>();
        int opens;
        boolean mirrorOpen;

        @Override
        public boolean policyOn() {
            return policy;
        }

        @Override
        public String keyName() {
            return "L";
        }

        @Override
        public CoopConvoSpeaker.Snapshot readDialog(boolean withText) {
            if (dialog == null || withText) {
                return dialog;
            }
            // The live reader skips the text and options while nobody listens.
            return new CoopConvoSpeaker.Snapshot(dialog.identity(), dialog.title(), dialog.screen(),
                    dialog.targetId(), dialog.person(), List.of(), List.of());
        }

        @Override
        public boolean localFree() {
            return free && dialog == null && !mirrorOpen;
        }

        @Override
        public boolean flashOption(int index, String text) {
            flashes.add(index + ":" + text);
            return true;
        }

        @Override
        public void notice(String line) {
            notices.add(line);
        }

        @Override
        public void feed(String line) {
            feeds.add(line);
        }

        @Override
        public void openMirror(CoopConvo convo) {
            opens++;
            mirrorOpen = true;
        }

        @Override
        public void closeMirror(String why) {
            closes.add(why);
            mirrorOpen = false;
        }
    }

    /** Two players wired through their links; {@link #step} ticks both and delivers both outboxes. */
    static final class Pair {
        final Link linkA = new Link("Bea");
        final Link linkB = new Link("Ash");
        final Engine gameA = new Engine();
        final Engine gameB = new Engine();
        final CoopConvo a = new CoopConvo(linkA, gameA, "a");
        final CoopConvo b = new CoopConvo(linkB, gameB, "b");
        long now = 1_000L;
        /** While true, what either side sends is lost. */
        boolean dropping;

        void step(long millis) {
            now += millis;
            a.tick(now, false);
            b.tick(now, false);
            deliver();
        }

        void steps(int count, long millis) {
            for (int i = 0; i < count; i++) {
                step(millis);
            }
        }

        void deliver() {
            List<Link.Sent> toB = new ArrayList<>(linkA.outbox);
            List<Link.Sent> toA = new ArrayList<>(linkB.outbox);
            linkA.outbox.clear();
            linkB.outbox.clear();
            if (dropping) {
                return;
            }
            for (Link.Sent sent : toB) {
                b.onMessage(sent.type(), sent.body(), now);
            }
            for (Link.Sent sent : toA) {
                a.onMessage(sent.type(), sent.body(), now);
            }
        }
    }
}
