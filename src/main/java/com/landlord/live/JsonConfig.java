package com.landlord.live;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.fasterxml.jackson.databind.ser.std.StdSerializer;
import com.landlord.rules.PlayerId;
import io.quarkus.jackson.ObjectMapperCustomizer;
import jakarta.inject.Singleton;

import java.io.IOException;

/** Wire format tweaks: a {@link PlayerId} goes out as its plain string, e.g. {@code "p1"}. */
@Singleton
public class JsonConfig implements ObjectMapperCustomizer {

    @Override
    public void customize(ObjectMapper mapper) {
        mapper.registerModule(new SimpleModule("lanco-landlords").addSerializer(new PlayerIdSerializer()));
    }

    static final class PlayerIdSerializer extends StdSerializer<PlayerId> {
        PlayerIdSerializer() {
            super(PlayerId.class);
        }

        @Override
        public void serialize(PlayerId id, JsonGenerator gen, SerializerProvider provider) throws IOException {
            gen.writeString(id.value());
        }
    }
}
