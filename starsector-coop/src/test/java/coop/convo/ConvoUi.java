package coop.convo;

import com.fs.starfarer.api.campaign.InteractionDialogAPI;
import com.fs.starfarer.api.campaign.OptionPanelAPI;
import com.fs.starfarer.api.campaign.TextPanelAPI;
import com.fs.starfarer.api.ui.ButtonAPI;
import com.fs.starfarer.api.ui.LabelAPI;
import com.fs.starfarer.api.ui.UIComponentAPI;
import com.fs.starfarer.api.ui.UIPanelAPI;

import java.awt.Color;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.Function;

import static coop.testing.ProxyDefaults.defaultValue;

/**
 * Proxy stand-ins for the dialog's panels. Each panel is also a {@link UIPanelAPI}, as the engine's
 * are, so the reader's {@code getChildrenCopy2()} walk finds labels and buttons in them.
 */
final class ConvoUi {

    private ConvoUi() {
    }

    @SuppressWarnings("unchecked")
    static <T> T proxy(Class<T> main, Class<?>[] extra, BiFunction<String, Object[], Object> answers) {
        Class<?>[] types = new Class<?>[1 + extra.length];
        types[0] = main;
        System.arraycopy(extra, 0, types, 1, extra.length);
        return (T) Proxy.newProxyInstance(ConvoUi.class.getClassLoader(), types, (self, method, args) -> {
            switch (method.getName()) {
                case "hashCode" -> {
                    return System.identityHashCode(self);
                }
                case "equals" -> {
                    return self == args[0];
                }
                case "toString" -> {
                    return main.getSimpleName();
                }
                default -> {
                }
            }
            Object answer = answers.apply(method.getName(), args == null ? new Object[0] : args);
            return answer == NONE ? defaultValue(method.getReturnType()) : answer;
        });
    }

    /** "No special answer": the proxy returns the type's default. */
    static final Object NONE = new Object();

    static LabelAPI label(String text, Color color) {
        return proxy(LabelAPI.class, new Class<?>[0], (name, args) -> switch (name) {
            case "getText" -> text;
            case "getColor" -> color;
            default -> NONE;
        });
    }

    /** A button that records its flashes in {@code flashes}. */
    static ButtonAPI button(String text, boolean enabled, List<String> flashes) {
        return proxy(ButtonAPI.class, new Class<?>[0], (name, args) -> switch (name) {
            case "getText" -> text;
            case "isEnabled" -> enabled;
            case "flash" -> {
                flashes.add(text);
                yield null;
            }
            default -> NONE;
        });
    }

    static UIPanelAPI panelOf(List<UIComponentAPI> children) {
        return proxy(UIPanelAPI.class, new Class<?>[0], (name, args) -> "getChildrenCopy2".equals(name)
                ? new ArrayList<>(children) : NONE);
    }

    /** A text panel kept as a list of lines, the way the copy changes it. */
    static final class Text {
        final List<String> lines = new ArrayList<>();
        int clears;
        final TextPanelAPI api = proxy(TextPanelAPI.class, new Class<?>[]{UIPanelAPI.class}, (name, args) -> {
            switch (name) {
                case "clear" -> {
                    lines.clear();
                    clears++;
                    return null;
                }
                case "addParagraph", "addPara" -> {
                    lines.add((String) args[0]);
                    return null;
                }
                case "replaceLastParagraph" -> {
                    lines.set(lines.size() - 1, (String) args[0]);
                    return null;
                }
                case "getChildrenCopy2" -> {
                    List<UIComponentAPI> out = new ArrayList<>();
                    for (String line : lines) {
                        out.add(label(line, null));
                    }
                    return out;
                }
                default -> {
                    return NONE;
                }
            }
        });
    }

    /** An option panel kept as a list of entries; its buttons flash into {@link #flashes}. */
    static final class Options {
        record Entry(String text, Object data, boolean enabled, String tooltip) {
        }

        final List<Entry> entries = new ArrayList<>();
        final List<String> flashes = new ArrayList<>();
        final OptionPanelAPI api = proxy(OptionPanelAPI.class, new Class<?>[]{UIPanelAPI.class}, (name, args) -> {
            switch (name) {
                case "clearOptions" -> {
                    entries.clear();
                    return null;
                }
                case "addOption" -> {
                    entries.add(new Entry((String) args[0], args[1], true, ""));
                    return null;
                }
                case "setEnabled" -> {
                    replace(args[0], e -> new Entry(e.text(), e.data(), (Boolean) args[1], e.tooltip()));
                    return null;
                }
                case "setTooltip" -> {
                    replace(args[0], e -> new Entry(e.text(), e.data(), e.enabled(), (String) args[1]));
                    return null;
                }
                case "getChildrenCopy2" -> {
                    List<UIComponentAPI> out = new ArrayList<>();
                    for (Entry entry : entries) {
                        out.add(button(entry.text(), entry.enabled(), flashes));
                    }
                    return out;
                }
                default -> {
                    return NONE;
                }
            }
        });

        private void replace(Object data, Function<Entry, Entry> change) {
            for (int i = 0; i < entries.size(); i++) {
                if (entries.get(i).data() == data) {
                    entries.set(i, change.apply(entries.get(i)));
                }
            }
        }

        List<String> texts() {
            return entries.stream().map(e -> e.enabled() ? e.text() : "(off) " + e.text()).toList();
        }

        Entry named(String text) {
            return entries.stream().filter(e -> e.text().equals(text)).findFirst().orElseThrow();
        }
    }

    /** The dialog around a {@link Text} and an {@link Options}. */
    static final class Dialog {
        final Text text = new Text();
        final Options options = new Options();
        final Map<String, Object> escape = new java.util.HashMap<>();
        int dismissals;
        final InteractionDialogAPI api = proxy(InteractionDialogAPI.class, new Class<?>[0], (name, args) -> {
            switch (name) {
                case "getTextPanel" -> {
                    return text.api;
                }
                case "getOptionPanel" -> {
                    return options.api;
                }
                case "setOptionOnEscape" -> {
                    escape.clear();
                    escape.put((String) args[0], args[1]);
                    return null;
                }
                case "dismiss" -> {
                    dismissals++;
                    return null;
                }
                default -> {
                    return NONE;
                }
            }
        });
    }
}
