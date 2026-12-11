package com.landlord.live;

import com.landlord.rules.Event;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.RecordComponent;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** An engine event as phones receive it: {@code {"type": "<record name>", ...its components}}. */
public final class EventJson {

    private EventJson() {
    }

    public static Map<String, Object> of(Event e) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("type", e.getClass().getSimpleName());
        for (RecordComponent c : e.getClass().getRecordComponents()) {
            try {
                out.put(c.getName(), c.getAccessor().invoke(e));
            } catch (IllegalAccessException | InvocationTargetException ex) {
                throw new IllegalStateException("can't read " + c.getName() + " of " + e, ex);
            }
        }
        return out;
    }

    public static List<Map<String, Object>> of(List<Event> events) {
        return events.stream().map(EventJson::of).toList();
    }
}
