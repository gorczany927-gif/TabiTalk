/*
 * Copyright 2026 TabiTalk contributors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package nie.translator.rtranslator.tabitalk;

import java.util.ArrayList;
import java.util.List;

/** Plain-text self-check report (pure Java, unit-tested). */
public final class SelfCheckReport {
    public enum Status { PASS, FAIL, SKIP, INFO }

    public static final class Item {
        public final String step;
        public final Status status;
        public final long millis;   // -1 when not timed
        public final String detail;

        Item(String step, Status status, long millis, String detail) {
            this.step = step;
            this.status = status;
            this.millis = millis;
            this.detail = detail == null ? "" : detail;
        }

        public String toLine() {
            StringBuilder sb = new StringBuilder();
            sb.append(symbol(status)).append(' ').append(step);
            if (millis >= 0) sb.append("（").append(millis).append(" ms）");
            if (!detail.isEmpty()) sb.append("：").append(detail);
            return sb.toString();
        }
    }

    private final List<Item> items = new ArrayList<>();
    private final String header;

    public SelfCheckReport(String header) {
        this.header = header;
    }

    public synchronized Item add(String step, Status status, long millis, String detail) {
        Item item = new Item(step, status, millis, detail);
        items.add(item);
        return item;
    }

    public synchronized int count(Status status) {
        int n = 0;
        for (Item item : items) if (item.status == status) n++;
        return n;
    }

    public synchronized String toText() {
        StringBuilder sb = new StringBuilder();
        sb.append(header).append('\n');
        for (Item item : items) sb.append(item.toLine()).append('\n');
        sb.append("—— 通过 ").append(count(Status.PASS))
                .append("，失败 ").append(count(Status.FAIL))
                .append("，跳过 ").append(count(Status.SKIP)).append(" ——\n");
        return sb.toString();
    }

    static String symbol(Status status) {
        switch (status) {
            case PASS: return "✅";
            case FAIL: return "❌";
            case SKIP: return "⏭";
            default: return "ℹ️";
        }
    }
}
