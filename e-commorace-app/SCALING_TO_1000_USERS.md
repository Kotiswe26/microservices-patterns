# Scaling E-Commerce Application to 1000 Users Per Second

This document analyzes the current application's capacity and provides recommendations for scaling to handle 1000 users per second.

## Current Capacity Assessment

### Current Configuration

**Rate Limiting:**
- Per-service limit: 10 requests/second
- Burst capacity: 20 requests
- Total theoretical capacity: ~80-160 requests/second across all services

**Pod Replicas:**
- 2 replicas per microservice (typical)
- 11 backend services + api-gateway (+ optional notification-service)
- Total pods: varies by HPA and optional services

**Database:**
- Single MySQL instance
- Default connection pool settings
- No read replicas

**Message Broker:**
- Single Kafka broker
- Single Zookeeper instance

**Caching:**
- Single Redis instance
- No clustering

### Current Limitations

1. **Rate Limiting Bottleneck**
   - Current limit of 10 req/s per service is too restrictive
   - Burst capacity of 20 is insufficient for peak loads
   - Rate limiter uses Redis, which may become a bottleneck

2. **Database Connection Pool**
   - Default HikariCP settings (typically 10 connections)
   - Cannot handle 1000 concurrent connections
   - Single MySQL instance becomes I/O bottleneck

3. **Kafka Throughput**
   - Single broker limits throughput
   - No partitioning for parallel processing
   - Consumer lag under high load

4. **Redis Performance**
   - Single instance limits rate limiting capacity
   - No persistence or high availability
   - Network bandwidth limitations

5. **Pod Resource Limits**
   - Current CPU/memory limits may be insufficient
   - Only 2 replicas per service
   - No horizontal pod autoscaling configured

6. **API Gateway Capacity**
   - Single point of entry
   - May become bottleneck with 1000 req/s
   - Circuit breakers may trigger frequently

## Required Changes for 1000 Users/Second

### 1. Increase Rate Limits

**Current Configuration:**
```yaml
# application.yml
resilience4j:
  ratelimiter:
    configs:
      default:
        limit-for-period: 10
        limit-refresh-period: 1s
        timeout-duration: 0
```

**Recommended Configuration:**
```yaml
resilience4j:
  ratelimiter:
    configs:
      default:
        limit-for-period: 500        # Increased from 10
        limit-refresh-period: 1s
        timeout-duration: 5s
        register-health-indicator: true
```

**API Gateway Configuration:**
```yaml
# api-gateway/src/main/resources/application.yml
spring:
  cloud:
    gateway:
      routes:
        - id: user-service
          uri: lb://user-service
          predicates:
            - Path=/api/users/**
          filters:
            - name: RequestRateLimiter
              args:
                key-resolver: "#{@userKeyResolver}"
                redis-rate-limiter.replenishRate: 500    # Increased from 10
                redis-rate-limiter.burstCapacity: 1000   # Increased from 20
```

### 2. Scale Pod Replicas

**Current:**
```yaml
# k8s/user-service-deployment.yaml
spec:
  replicas: 2
```

**Recommended:**
```yaml
spec:
  replicas: 10  # Increased from 2
```

**Horizontal Pod Autoscaler Configuration:**
```yaml
# k8s/hpa.yaml
apiVersion: autoscaling/v2
kind: HorizontalPodAutoscaler
metadata:
  name: user-service-hpa
  namespace: e-commerce
spec:
  scaleTargetRef:
    apiVersion: apps/v1
    kind: Deployment
    name: user-service
  minReplicas: 5
  maxReplicas: 20
  metrics:
  - type: Resource
    resource:
      name: cpu
      target:
        type: Utilization
        averageUtilization: 70
  - type: Resource
    resource:
      name: memory
      target:
        type: Utilization
        averageUtilization: 80
```

**Apply HPA to all services:**
```bash
kubectl apply -f k8s/hpa.yaml
```

### 3. Database Optimization

#### 3.1 Connection Pool Configuration

**Current (Default):**
```yaml
spring:
  datasource:
    hikari:
      maximum-pool-size: 10
```

**Recommended:**
```yaml
spring:
  datasource:
    hikari:
      maximum-pool-size: 100
      minimum-idle: 20
      connection-timeout: 30000
      idle-timeout: 600000
      max-lifetime: 1800000
      connection-test-query: SELECT 1
```

#### 3.2 MySQL Read Replicas

**Deployment Configuration:**
```yaml
# k8s/mysql-deployment.yaml
apiVersion: apps/v1
kind: StatefulSet
metadata:
  name: mysql
  namespace: e-commerce
spec:
  serviceName: mysql
  replicas: 3  # 1 master + 2 replicas
  template:
    spec:
      containers:
      - name: mysql
        image: mysql:8.0
        env:
        - name: MYSQL_REPLICATION_MODE
          value: "master"
        - name: MYSQL_REPLICATION_USER
          value: "replicator"
        - name: MYSQL_REPLICATION_PASSWORD
          valueFrom:
            secretKeyRef:
              name: mysql-secret
              key: replication-password
```

**Application Configuration for Read Replicas:**
```yaml
spring:
  datasource:
    master:
      url: jdbc:mysql://mysql-master:3306/user_service
      username: ${DB_USERNAME}
      password: ${DB_PASSWORD}
    slave:
      url: jdbc:mysql://mysql-slave:3306/user_service
      username: ${DB_USERNAME}
      password: ${DB_PASSWORD}
  jpa:
    properties:
      hibernate:
        jdbc:
          batch_size: 50
        order_inserts: true
        order_updates: true
```

#### 3.3 Database Sharding (Advanced)

For extreme scaling, consider horizontal sharding:

```yaml
# Shard by user ID
sharding:
  tables:
    users:
      database-strategy:
        standard:
          sharding-column: id
          sharding-algorithm-name: user-sharding-algorithm
  sharding-algorithms:
    user-sharding-algorithm:
      type: MOD
      props:
        sharding-count: 4
```

### 4. Kafka Scaling

#### 4.1 Kafka Cluster Configuration

**Current:**
```yaml
# k8s/kafka-deployment.yaml
spec:
  replicas: 1
```

**Recommended:**
```yaml
# k8s/kafka-cluster.yaml
apiVersion: apps/v1
kind: StatefulSet
metadata:
  name: kafka
  namespace: e-commerce
spec:
  serviceName: kafka
  replicas: 5  # 5-broker cluster
  template:
    spec:
      containers:
      - name: kafka
        image: confluentinc/cp-kafka:7.5.0
        env:
        - name: KAFKA_BROKER_ID
          value: "1"
        - name: KAFKA_ZOOKEEPER_CONNECT
          value: "zookeeper:2181"
        - name: KAFKA_ADVERTISED_LISTENERS
          value: "PLAINTEXT://kafka-0.kafka:9092,PLAINTEXT_HOST://localhost:9092"
        - name: KAFKA_NUM_PARTITIONS
          value: "10"
        - name: KAFKA_NUM_REPLICATION_FACTOR
          value: "3"
        - name: KAFKA_LOG_RETENTION_HOURS
          value: "168"
        - name: KAFKA_LOG_SEGMENT_BYTES
          value: "1073741824"
```

**Topic Configuration:**
```bash
# Create topics with appropriate partitions
kafka-topics --create --topic orders --partitions 10 --replication-factor 3 --bootstrap-server kafka:9092
kafka-topics --create --topic payments --partitions 10 --replication-factor 3 --bootstrap-server kafka:9092
kafka-topics --create --topic deliveries --partitions 10 --replication-factor 3 --bootstrap-server kafka:9092
```

#### 4.2 Consumer Configuration

**Application Configuration:**
```yaml
spring:
  kafka:
    consumer:
      group-id: order-service-group
      auto-offset-reset: earliest
      max-poll-records: 500
      max-poll-interval-ms: 300000
    listener:
      concurrency: 10  # Increase consumer threads
```

### 5. Redis Scaling

#### 5.1 Redis Cluster Configuration

**Current:**
```yaml
# k8s/redis-deployment.yaml
spec:
  replicas: 1
```

**Recommended (Redis Sentinel):**
```yaml
# k8s/redis-sentinel.yaml
apiVersion: apps/v1
kind: StatefulSet
metadata:
  name: redis
  namespace: e-commerce
spec:
  serviceName: redis
  replicas: 3  # 1 master + 2 slaves
  template:
    spec:
      containers:
      - name: redis
        image: redis:7-alpine
        command:
          - redis-server
          - --appendonly yes
          - --cluster-enabled yes
        env:
        - name: REDIS_REPLICATION_MODE
          value: "master"
```

**Application Configuration:**
```yaml
spring:
  redis:
    cluster:
      nodes:
        - redis-0.redis:6379
        - redis-1.redis:6379
        - redis-2.redis:6379
      max-redirects: 3
    lettuce:
      pool:
        max-active: 100
        max-idle: 20
        min-idle: 5
```

#### 5.2 Redis for Rate Limiting

**Optimized Rate Limiter Configuration:**
```yaml
spring:
  cloud:
    gateway:
      routes:
        - id: user-service
          filters:
            - name: RequestRateLimiter
              args:
                redis-rate-limiter:
                  replenishRate: 500
                  burstCapacity: 1000
                  requestedTokens: 1
```

### 6. API Gateway Scaling

**Increase Replicas:**
```yaml
# k8s/api-gateway-deployment.yaml
spec:
  replicas: 5  # Increased from 2
```

**Resource Limits:**
```yaml
resources:
  requests:
    memory: "1Gi"
    cpu: "500m"
  limits:
    memory: "2Gi"
    cpu: "1000m"
```

**Load Balancer Configuration:**
```yaml
# k8s/api-gateway-service.yaml
apiVersion: v1
kind: Service
metadata:
  name: api-gateway
  namespace: e-commerce
spec:
  selector:
    app: api-gateway
  ports:
  - port: 8080
    targetPort: 8080
  type: LoadBalancer  # Use LoadBalancer for external access
```

### 7. Caching Strategy

#### 7.1 Application-Level Caching

```java
// Add caching annotations
@Service
@CacheConfig(cacheNames = "users")
public class UserService {
    
    @Cacheable(key = "#id")
    public UserDto getUserById(Long id) {
        // ...
    }
    
    @CacheEvict(key = "#id")
    public void deleteUser(Long id) {
        // ...
    }
}
```

**Configuration:**
```yaml
spring:
  cache:
    type: redis
    redis:
      time-to-live: 600000  # 10 minutes
      cache-null-values: false
```

#### 7.2 CDN for Static Content

```yaml
# Use CDN for static assets
apiVersion: v1
kind: Ingress
metadata:
  name: api-gateway-ingress
  annotations:
    nginx.ingress.kubernetes.io/enable-cors: "true"
    nginx.ingress.kubernetes.io/cors-allow-origin: "*"
spec:
  rules:
  - host: api.example.com
    http:
      paths:
      - path: /
        pathType: Prefix
        backend:
          service:
            name: api-gateway
            port:
              number: 8080
```

### 8. Resource Limits Adjustment

**Update all deployment manifests:**

```yaml
# Example for user-service
resources:
  requests:
    memory: "1Gi"      # Increased from 512Mi
    cpu: "500m"        # Increased from 250m
  limits:
    memory: "2Gi"      # Increased from 1Gi
    cpu: "1000m"       # Increased from 500m
```

**Apply to all services:**
```bash
for service in user-service cart-service order-service payment-service invoice-service inventory-service delivery-service api-gateway; do
  kubectl set resources deployment/$service \
    --requests=memory=1Gi,cpu=500m \
    --limits=memory=2Gi,cpu=1000m \
    -n e-commerce
done
```

### 9. Connection Pooling for External Services

**HTTP Client Configuration:**
```yaml
spring:
  web:
    client:
      connect-timeout: 5000
      read-timeout: 5000
  cloud:
    openfeign:
      client:
        config:
          default:
            connectTimeout: 5000
            readTimeout: 5000
            loggerLevel: basic
```

**Kafka Producer Configuration:**
```yaml
spring:
  kafka:
    producer:
      acks: all
      retries: 3
      batch-size: 16384
      linger-ms: 10
      buffer-memory: 33554432
      max-in-flight-requests-per-connection: 5
```

### 10. Monitoring and Alerting

**Prometheus Configuration:**
```yaml
# k8s/prometheus-config.yaml
apiVersion: v1
kind: ConfigMap
metadata:
  name: prometheus-config
  namespace: e-commerce
data:
  prometheus.yml: |
    global:
      scrape_interval: 15s
    scrape_configs:
      - job_name: 'kubernetes-pods'
        kubernetes_sd_configs:
          - role: pod
            namespaces:
              names:
                - e-commerce
        relabel_configs:
          - source_labels: [__meta_kubernetes_pod_annotation_prometheus_io_scrape]
            action: keep
            regex: true
```

**Grafana Dashboards:**
- Request rate per service
- Response time percentiles (P50, P95, P99)
- Error rate
- Database connection pool usage
- Kafka consumer lag
- Redis hit rate
- CPU and memory utilization

## Implementation Steps

### Phase 1: Infrastructure Scaling (Week 1)

1. **Increase Kubernetes Node Capacity**
   ```bash
   # Add more nodes to cluster
   kubectl scale nodepool --cluster=<cluster-name> --node-pool=default --num-nodes=5
   ```

2. **Deploy Redis Cluster**
   ```bash
   kubectl apply -f k8s/redis-sentinel.yaml
   ```

3. **Deploy Kafka Cluster**
   ```bash
   kubectl apply -f k8s/kafka-cluster.yaml
   ```

4. **Deploy MySQL Read Replicas**
   ```bash
   kubectl apply -f k8s/mysql-replicas.yaml
   ```

### Phase 2: Application Configuration (Week 2)

1. **Update Rate Limits**
   ```bash
   # Update ConfigMap
   kubectl edit configmap app-config -n e-commerce
   
   # Restart services to pick up changes
   kubectl rollout restart deployment -l app -n e-commerce
   ```

2. **Update Connection Pool Settings**
   ```bash
   # Update application.yml in ConfigMap
   kubectl edit configmap app-config -n e-commerce
   ```

3. **Scale Pod Replicas**
   ```bash
   kubectl scale deployment user-service --replicas=10 -n e-commerce
   kubectl scale deployment cart-service --replicas=10 -n e-commerce
   kubectl scale deployment order-service --replicas=10 -n e-commerce
   kubectl scale deployment payment-service --replicas=10 -n e-commerce
   kubectl scale deployment invoice-service --replicas=10 -n e-commerce
   kubectl scale deployment inventory-service --replicas=10 -n e-commerce
   kubectl scale deployment delivery-service --replicas=10 -n e-commerce
   kubectl scale deployment api-gateway --replicas=5 -n e-commerce
   ```

4. **Configure HPA**
   ```bash
   kubectl apply -f k8s/hpa.yaml
   ```

### Phase 3: Testing and Optimization (Week 3)

1. **Load Testing**
   ```bash
   # Run load tests with increasing load
   k6 run load-test.js
   ```

2. **Monitor Performance**
   ```bash
   # Check metrics
   kubectl top pods -n e-commerce
   kubectl top nodes
   ```

3. **Optimize Based on Results**
   - Adjust resource limits
   - Tune database queries
   - Optimize Kafka partitions
   - Fine-tune Redis configuration

### Phase 4: Production Rollout (Week 4)

1. **Blue-Green Deployment**
   ```bash
   # Deploy new version alongside old version
   kubectl apply -f k8s/v2-deployments.yaml
   
   # Switch traffic gradually
   kubectl patch service api-gateway -p '{"spec":{"selector":{"version":"v2"}}}'
   ```

2. **Canary Release**
   ```bash
   # Deploy to subset of users
   kubectl apply -f k8s/canary-deployment.yaml
   ```

3. **Full Rollout**
   ```bash
   # Monitor for issues
   # If stable, complete rollout
   kubectl scale deployment user-service --replicas=20 -n e-commerce
   ```

## Cost Considerations

### Infrastructure Costs

**Current Setup (Estimated):**
- Kubernetes nodes: 3 nodes × $50/month = $150/month
- Storage: 100GB × $0.10/GB = $10/month
- Total: ~$160/month

**Scaled Setup (Estimated):**
- Kubernetes nodes: 10 nodes × $50/month = $500/month
- Storage: 500GB × $0.10/GB = $50/month
- Load balancer: $20/month
- Total: ~$570/month

### Optimization Strategies

1. **Use Spot Instances** for non-critical workloads
2. **Auto-scaling** to scale down during low traffic
3. **Reserved Instances** for predictable baseline load
4. **Right-sizing** based on actual usage metrics

## Monitoring Metrics

### Key Performance Indicators

1. **Throughput**
   - Requests per second
   - Messages per second
   - Database queries per second

2. **Latency**
   - P50 response time: < 200ms
   - P95 response time: < 500ms
   - P99 response time: < 1000ms

3. **Error Rate**
   - HTTP 4xx errors: < 1%
   - HTTP 5xx errors: < 0.1%
   - Database errors: < 0.01%

4. **Resource Utilization**
   - CPU: < 70%
   - Memory: < 80%
   - Disk I/O: < 80%

5. **Database Performance**
   - Connection pool usage: < 80%
   - Query time: < 100ms
   - Replication lag: < 1s

6. **Kafka Performance**
   - Consumer lag: < 1000 messages
   - Producer throughput: > 1000 msg/s
   - Broker CPU: < 70%

7. **Redis Performance**
   - Hit rate: > 90%
   - Connection count: < 1000
   - Memory usage: < 80%

## Conclusion

**Yes, the application can be scaled to handle 1000 users per second** with the following changes:

1. **Increase rate limits** from 10 to 500 req/s per service
2. **Scale pod replicas** from 2 to 10 per service
3. **Optimize database** with connection pooling and read replicas
4. **Scale Kafka** to a 5-broker cluster
5. **Implement Redis cluster** for high availability
6. **Increase resource limits** for all services
7. **Configure HPA** for automatic scaling
8. **Implement caching** to reduce database load
9. **Add monitoring** to identify bottlenecks
10. **Test incrementally** to validate capacity

**Estimated Timeline:** 4 weeks for complete implementation
**Estimated Cost Increase:** ~$400/month additional infrastructure cost
**Success Criteria:** P95 latency < 500ms at 1000 req/s with < 1% error rate

The key is to implement these changes incrementally, test at each stage, and monitor performance metrics to ensure the system can handle the increased load.
