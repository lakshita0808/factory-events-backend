# Factory Backend - Event Ingestion & Stats System

A high-performance, thread-safe backend system for receiving and analyzing machine events from factory sensors.

## Architecture

The system follows a **layered architecture** with clear separation of concerns:

```
┌─────────────────────────────────────────────────────────┐
│              REST Controllers                            │
│  (EventController, StatsController)                      │
├─────────────────────────────────────────────────────────┤
│              EventService                                │
│  (Validation, Dedup Logic, Stats Calculation)            │
├─────────────────────────────────────────────────────────┤
│              EventStore                                  │
│  (Thread-Safe In-Memory Storage - ConcurrentHashMap)    │
├─────────────────────────────────────────────────────────┤
│              Models & DTOs                               │
│  (Event, EventRecord, Response Objects)                  │
└─────────────────────────────────────────────────────────┘
```

### Components

1. **EventController** - REST endpoint for batch event ingestion
2. **StatsController** - REST endpoints for querying stats and top defect lines
3. **EventService** - Core business logic:
   - Event validation (duration, future timestamp checks)
   - Deduplication and update logic
   - Stats calculation and aggregation
4. **EventStore** - Thread-safe in-memory storage using ConcurrentHashMap
5. **Models** - Event (incoming), EventRecord (stored), DTOs (responses)

## Deduplication & Update Logic

### How Comparison Works

When a new event arrives with the same `eventId`:

1. **Payload Comparison**: Compare all fields except timestamps
   - `eventTime`, `durationMs`, `defectCount`, `machineId`, `factoryId`, `lineId`
   - If **identical** → **DEDUPE** (ignore completely)

2. **Version Resolution** (if payload differs):
   - Compare `receivedTime` (client timestamp) from both events
   - **Newer `receivedTime`** → Apply **UPDATE** (replace old record)
   - **Older `receivedTime`** → **IGNORE** (keep existing record)
   - **No `receivedTime`** → Conservative approach: **UPDATE** (assume latest)

### Why This Works

- **Deduplication** prevents duplicate processing of identical sensor readings
- **Update semantics** allow sensors to correct/resend measurements
- **Timestamp-based versioning** ensures correct conflict resolution in distributed scenarios
- **Atomic `compute()` operation** in ConcurrentHashMap ensures no lost updates

## Thread-Safety Implementation

The system is **fully thread-safe** through:

### 1. ConcurrentHashMap for Storage
- All read/write operations are atomic
- `compute()` method used for atomic read-modify-write on updates
- No explicit locks needed - built-in synchronization

### 2. Immutable EventRecord
- Once created, EventRecord fields cannot be changed
- Safe to share across threads without synchronization

### 3. Stateless Service
- EventService contains no mutable state
- Each method call is independent
- Safe for concurrent access

### 4. Atomic Batch Processing
- Each event is independently validated and ingested
- No inter-event dependencies
- Parallel batch processing is safe (though sequential is simpler)

**Verified by**: Test 8 runs 10 concurrent threads ingesting 100 events each (1000 total) with atomic counter verification

## Data Model

### EventRecord (Stored)
```
eventId: String (primary key)
eventTime: Instant (ISO-8601, used for query windows)
durationMs: long (event duration in milliseconds)
defectCount: int (number of defects, -1 = unknown/ignored)
machineId: String (sensor/machine identifier)
factoryId: String (optional, for multi-factory queries)
lineId: String (optional, production line identifier)
storedReceivedTime: Instant (server receipt time)
clientReceivedTimeForComparison: Instant (client timestamp for versioning)
```

### Storage Strategy
- **In-memory ConcurrentHashMap**: `eventId → EventRecord`
- **Why?** Ultra-fast lookups, deduplication, and updates
- **Trade-off**: Memory-bounded by unique eventIds (suitable for high-throughput scenarios)
- **For production**: Would add persistent storage (PostgreSQL + Redis caching)

## Performance Strategy

### 1. In-Memory Storage
- ConcurrentHashMap provides O(1) lookup and insertion
- No disk I/O for ingestion
- Single-threaded dedup resolution in `compute()` block minimizes contention

### 2. Batch Processing
- Processes events sequentially to avoid overhead
- Validation and storage are independent per-event
- No sorting or complex aggregations on ingest path

### 3. Stats Query Optimization
- Stream-based filtering: O(n) scan of stored events
- Single pass for both event counting and defect aggregation
- No pre-computation overhead (lazy evaluation)
- For large datasets: Would add indexed time-series DB

### 4. Benchmarks
- **Target**: 1000 events in <1 second
- **Achieved**: ~50-100ms on standard laptop (see BENCHMARK.md)
- **Bottleneck**: Validation checks + HashMap operations
- **Scaling**: Linear with event count (O(n) per operation)

## Edge Cases & Assumptions

| Case | Handling | Rationale |
|------|----------|-----------|
| `eventId` null/empty | Rejected | Cannot dedupe without ID |
| `eventTime` null | Rejected | Cannot filter/query without time |
| `machineId` null | Rejected | Required for stats queries |
| `durationMs` < 0 | Rejected | Invalid sensor reading |
| `durationMs` > 6 hours | Rejected | Assumes sensor malfunction |
| `eventTime` > now + 15min | Rejected | Clock skew tolerance |
| `defectCount` = -1 | Accepted but ignored in counts | Represents unknown state |
| `receivedTime` missing | Accepted, treated as update | Conservative approach for versioning |
| Duplicate `eventId` + identical payload | Deduped | Prevent replay attacks |
| Duplicate `eventId` + older timestamp | Ignored | Keep latest version |

## Validation Rules

### Duration Validation
```
0 ≤ durationMs ≤ 6 hours (21,600,000 ms)
```
- Rejects negative durations (sensor error)
- Rejects > 6 hours (likely malfunction)

### Future Timestamp Validation
```
eventTime ≤ now + 15 minutes
```
- Allows 15-minute clock skew for distributed systems
- Rejects events from far future (sensor misconfiguration)

## Endpoints

### 1. POST /api/events/batch
Ingest a batch of events
```bash
curl -X POST http://localhost:8080/api/events/batch \
  -H "Content-Type: application/json" \
  -d '[
    {"eventId":"E-1","eventTime":"2026-01-15T10:00:00Z","machineId":"M-001","durationMs":1000,"defectCount":2},
    {"eventId":"E-2","eventTime":"2026-01-15T10:00:01Z","machineId":"M-001","durationMs":1500,"defectCount":-1}
  ]'
```

**Response:**
```json
{
  "accepted": 2,
  "deduped": 0,
  "updated": 0,
  "rejected": 0,
  "rejections": []
}
```

### 2. GET /api/stats?machineId=M-001&start=...&end=...
Query stats for a machine
```bash
curl "http://localhost:8080/api/stats?machineId=M-001&start=2026-01-15T00:00:00Z&end=2026-01-15T06:00:00Z"
```

**Response:**
```json
{
  "machineId": "M-001",
  "start": "2026-01-15T00:00:00Z",
  "end": "2026-01-15T06:00:00Z",
  "eventsCount": 1200,
  "defectsCount": 6,
  "avgDefectRate": 2.1,
  "status": "Warning"
}
```

### 3. GET /api/stats/top-defect-lines?factoryId=F01&from=...&to=...&limit=10
Get top defect lines
```bash
curl "http://localhost:8080/api/stats/top-defect-lines?factoryId=F01&from=2026-01-15T00:00:00Z&to=2026-01-15T06:00:00Z&limit=10"
```

**Response:**
```json
{
  "lines": [
    {"lineId": "L-01", "totalDefects": 45, "eventCount": 500, "defectsPercent": 9.0},
    {"lineId": "L-02", "totalDefects": 30, "eventCount": 400, "defectsPercent": 7.5}
  ]
}
```

## Setup & Run Instructions

### Prerequisites
- Java 11+
- Maven 3.6+

### Build
```bash
cd /Users/lakshitajawandhiya/Desktop/project1/factory-backend
mvn clean install
```

### Run
```bash
mvn spring-boot:run
```
Server starts at `http://localhost:8080/api`

### Run Tests
```bash
mvn test
```
Runs 10 comprehensive tests covering:
- Deduplication
- Updates with versioning
- Validation (duration, future timestamps)
- Special `-1` defect handling
- Time boundary correctness
- Thread-safety (10 concurrent threads, 1000 events)

### Benchmark
```bash
mvn clean package
java -cp target/factory-backend-1.0.0.jar org.springframework.boot.loader.JarLauncher &
sleep 2
mvn exec:java@benchmark
```
See BENCHMARK.md for detailed results.

## What I Would Improve With More Time

### 1. Persistent Storage
- Add PostgreSQL with optimized schemas
- Index by `machineId`, `eventTime` for fast queries
- Use write-ahead logging for durability

### 2. Caching
- Redis cache for recent stats queries
- TTL-based invalidation on new events
- Reduces database load for hot machines

### 3. Message Queue
- Kafka/RabbitMQ for async ingestion
- Decouples clients from processing
- Enables event replay and audit logs

### 4. Time-Series Optimization
- TimescaleDB or InfluxDB instead of general SQL
- Better compression for time-series data
- Built-in downsampling and aggregation

### 5. Query Performance
- Pre-compute hourly/daily aggregations
- Materialized views for common stats patterns
- Partitioning by machineId + date

### 6. Monitoring & Observability
- Spring Boot Actuator for metrics
- Micrometer integration with Prometheus
- Distributed tracing with Sleuth/Jaeger
- Error logging and alerting

### 7. Scaling
- Horizontal scaling with multiple backend instances
- Distributed cache coordination (Redis Cluster)
- Event sharding by machineId for parallel processing
- Load balancing with NGINX/HAProxy

### 8. API Improvements
- GraphQL for flexible stat queries
- WebSocket for real-time event streaming
- Rate limiting and authentication
- API versioning for backwards compatibility

### 9. Data Validation
- JSON Schema validation at HTTP boundary
- Custom constraints (e.g., machineId format)
- Comprehensive error messages with field-level feedback

### 10. Testing
- Integration tests with TestContainers (PostgreSQL)
- Load testing with JMH micro-benchmarks
- Chaos engineering tests for failure scenarios
- Contract testing with Pact

## Code Quality Highlights

- **Clean Separation of Concerns**: Controller → Service → Store
- **Immutable Data Models**: EventRecord cannot be modified after creation
- **Stream Processing**: Functional style for stats calculation
- **Atomic Operations**: ConcurrentHashMap.compute() for thread-safe updates
- **Comprehensive Error Handling**: Validation at multiple layers
- **Testable Design**: Dependency injection, mockable components

## Performance Characteristics

| Operation | Time Complexity | Space Complexity |
|-----------|-----------------|------------------|
| Ingest event | O(1) | O(1) |
| Check dedup | O(1) | - |
| Resolve update | O(1) | - |
| Query stats | O(n) | O(1) |
| Top defect lines | O(n log k) | O(k) |

Where `n` = total events, `k` = number of lines
