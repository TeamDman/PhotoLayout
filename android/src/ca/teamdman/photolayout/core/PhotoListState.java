package ca.teamdman.photolayout.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Ordered list of selected photos with duplicate skipping and pairing helpers.
 */
public final class PhotoListState {
    public static final class AddResult {
        public final int addedCount;
        public final int skippedDuplicates;

        public AddResult(int addedCount, int skippedDuplicates) {
            this.addedCount = addedCount;
            this.skippedDuplicates = skippedDuplicates;
        }
    }

    private final List<PhotoInput> items = new ArrayList<>();

    public AddResult addAll(List<PhotoInput> incoming) {
        if (incoming == null || incoming.isEmpty()) {
            return new AddResult(0, 0);
        }
        Set<String> seen = new HashSet<>();
        for (PhotoInput existing : items) {
            seen.add(existing.id());
        }
        int added = 0;
        int skipped = 0;
        for (PhotoInput item : incoming) {
            if (seen.add(item.id())) {
                items.add(item);
                added++;
            } else {
                skipped++;
            }
        }
        return new AddResult(added, skipped);
    }

    public PhotoInput removeAt(int index) {
        return items.remove(index);
    }

    public boolean moveUp(int index) {
        if (index <= 0 || index >= items.size()) {
            return false;
        }
        Collections.swap(items, index, index - 1);
        return true;
    }

    public boolean moveDown(int index) {
        if (index < 0 || index >= items.size() - 1) {
            return false;
        }
        Collections.swap(items, index, index + 1);
        return true;
    }

    public void clear() {
        items.clear();
    }

    public List<PhotoInput> items() {
        return Collections.unmodifiableList(new ArrayList<>(items));
    }

    public int size() {
        return items.size();
    }

    public boolean isEmpty() {
        return items.isEmpty();
    }

    public boolean isOddCount() {
        return (items.size() % 2) != 0;
    }

    public int pairCount() {
        return items.size() / 2;
    }

    public static String slotLabel(int index) {
        int pairNumber = (index / 2) + 1;
        String position = (index % 2 == 0) ? "top" : "bottom";
        return pairNumber + " " + position;
    }
}
