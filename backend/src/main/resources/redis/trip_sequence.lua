-- The next sequence number for a trip's real-time messages.
--
-- One more than the last, and never less than Redis' clock in milliseconds. Counting
-- alone, a counter Redis lost (a restart, empty) or got back older (a failover)
-- would start again lower, and a client that stayed open would ignore everything
-- until the numbers passed what it had seen. The clock carries on past them: a trip
-- sends nowhere near one message a millisecond.
--
-- Both, and the TTL, in one step: as separate calls, two instances could take the
-- same number, and a crash between them would leave a counter that never expires.
--
-- KEYS[1] trip:seq:{tripId}   ARGV[1] ttlMs (section 7: 24 hours)
-- Returns the new value.

local now = redis.call('TIME')
local next = math.max(
  (tonumber(redis.call('GET', KEYS[1])) or 0) + 1,
  now[1] * 1000 + math.floor(now[2] / 1000))
redis.call('SET', KEYS[1], next, 'PX', ARGV[1])
return next
