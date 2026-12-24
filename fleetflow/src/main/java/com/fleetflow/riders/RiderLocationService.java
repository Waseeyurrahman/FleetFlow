package com.fleetflow.riders;

import java.util.List;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Service;

@Service
public class RiderLocationService {

    private static final List<String> KEYS
            = List.of(

            "fleetflow:riders:geo",
            "fleetflow:riders:last-seen"
    );
    private static final long INACTIVITY_TIMEOUT_MS = 60_000L;

    private static final RedisScript<Long> SAVE = RedisScript.of("""
            local kind = redis.call('TYPE', KEYS[2]).ok

            if kind ~= 'none' and kind ~= 'zset' then
                return redis.error_reply('Invalid heartbeat key type')
            end

            local t = redis.call('TIME')

            local now = t[1] * 1000 + math.floor(t[2] / 1000)

            redis.call('GEOADD', KEYS[1], ARGV[1], ARGV[2], ARGV[3])

            redis.call('ZADD', KEYS[2], now, ARGV[3])

            return now
            """, Long.class);
    private static final RedisScript<Long> CHECK_ACTIVE =
            RedisScript.of("""
            local last = redis.call('ZSCORE', KEYS[1], ARGV[1])

            if not last then
                return 0
            end

            local t = redis.call('TIME')

            local now = t[1] * 1000
                        + math.floor(t[2] / 1000)

            local age = now - tonumber(last)

            if age >= 0 and age < tonumber(ARGV[2]) then
                return 1
            end

            return 0
            """, Long.class);
    @SuppressWarnings("rawtypes")
    private static final RedisScript<List> NEARBY =
            RedisScript.of("""
            local ids = redis.call('GEOSEARCH', KEYS[1],
                'FROMLONLAT', ARGV[1], ARGV[2],
                'BYRADIUS', ARGV[3], 'km', 'ASC')

            local t = redis.call('TIME')

            local now = t[1] * 1000
                        + math.floor(t[2] / 1000)

            local timeout = tonumber(ARGV[4])

            local active = {}

            for _, id in ipairs(ids) do

                local last = redis.call(
                    'ZSCORE', KEYS[2], id
                )

                if last then

                    local age = now - tonumber(last)

                    if age >= 0 and age < timeout then
                        table.insert(active, id)
                    end

                end

            end

            return active
            """, List.class);

    private final StringRedisTemplate redis;

    public RiderLocationService(StringRedisTemplate redis) {
        this.redis = redis;
    }

    public long update(long riderId, double lat, double lng) {

        if (riderId <= 0 || !Double.isFinite(lat)
                || !Double.isFinite(lng)
                || Math.abs(lat) > 85.05112878
                || Math.abs(lng) > 180) {

            throw new IllegalArgumentException(
                    "Invalid rider ID or coordinates"
            );
        }

        Long lastSeen = redis.execute(
                SAVE,
                KEYS,
                Double.toString(lng),
                Double.toString(lat),
                Long.toString(riderId)
        );

        if (lastSeen == null) {
            throw new IllegalStateException(
                    "Missing Redis heartbeat timestamp"
            );
        }

        return lastSeen;
    }
    public boolean isActive(long riderId) {

        Long result = redis.execute(
                CHECK_ACTIVE,
                List.of(KEYS.get(1)),
                Long.toString(riderId),
                Long.toString(INACTIVITY_TIMEOUT_MS)
        );

        return Long.valueOf(1L).equals(result);
    }
    public List<Long> nearbyActive(
            double lat,
            double lng,
            double radiusKm) {

        if (!Double.isFinite(lat)
                || !Double.isFinite(lng)
                || Math.abs(lat) > 85.05112878
                || Math.abs(lng) > 180
                || !Double.isFinite(radiusKm)
                || radiusKm <= 0) {

            throw new IllegalArgumentException(
                    "Invalid search coordinates or radius"
            );
        }

        List<?> ids = redis.execute(
                NEARBY,
                KEYS,
                Double.toString(lng),
                Double.toString(lat),
                Double.toString(radiusKm),
                Long.toString(INACTIVITY_TIMEOUT_MS)
        );

        if (ids == null) {
            throw new IllegalStateException(
                    "Missing Redis search result"
            );
        }

        return ids.stream()
                .map(id -> Long.valueOf((String) id))
                .toList();
    }
}