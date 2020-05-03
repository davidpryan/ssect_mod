package data.scripts.coopcombat.settings;

//A mapping of configured action-key-index where index is the Keyboard key to check
public class ActionKeyIndex {
    public final String action;
    public final String key;
    public final int index;

    public ActionKeyIndex(String action, String key, int index) {
        this.action = action;
        this.key = key;
        this.index = index;
    }

    @Override
    public String toString() {
        return "ActionKeyIndex{" +
                "action='" + action + '\'' +
                ", key='" + key + '\'' +
                ", index=" + index +
                '}';
    }
}
