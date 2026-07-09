# Load Testing Guide for E-Commerce Application

This comprehensive guide provides detailed instructions on how to test and replicate 1000 users accessing the e-commerce application using various load testing tools and methodologies.

## Table of Contents

1. [Overview](#overview)
2. [Load Testing Tools](#load-testing-tools)
3. [Test Scenarios](#test-scenarios)
4. [Tool-Specific Implementations](#tool-specific-implementations)
5. [Kubernetes-Based Load Testing](#kubernetes-based-load-testing)
6. [Testing Strategy](#testing-strategy)
7. [Metrics and Monitoring](#metrics-and-monitoring)
8. [Analysis and Reporting](#analysis-and-reporting)
9. [Best Practices](#best-practices)

---

## Overview

Load testing is crucial to ensure the e-commerce application can handle 1000 concurrent users. This guide covers multiple approaches and tools to simulate realistic user traffic and measure system performance.

### Objectives

- Simulate 1000 concurrent users accessing the application
- Measure response times, throughput, and error rates
- Identify performance bottlenecks
- Validate system capacity and scalability
- Ensure system stability under load

### Test Environment

- **Target**: API Gateway at `http://localhost:8080` or Kubernetes service
- **Duration**: 10-30 minutes per test
- **Ramp-up**: Gradual increase from 0 to 1000 users
- **Mix of Operations**: Read (GET) and Write (POST, PUT, DELETE) operations

---

## Load Testing Tools

### Tool Comparison

| Tool | Language | Pros | Cons | Best For |
|------|----------|------|------|----------|
| **k6** | JavaScript | Modern, scriptable, good reporting | Learning curve for complex scenarios | CI/CD integration, modern teams |
| **JMeter** | Java | Feature-rich, GUI, mature | Resource-heavy, complex UI | Traditional QA teams, complex scenarios |
| **Gatling** | Scala | High performance, DSL | Scala learning curve | Performance engineers |
| **Locust** | Python | Easy to use, distributed | Python dependency | Python developers, distributed testing |
| **Apache Bench** | CLI | Simple, lightweight | Limited features | Quick smoke tests |

---

## Test Scenarios

### Scenario 1: User Registration Flow

**Description**: Simulate new users registering on the platform

**Steps**:
1. POST `/api/users` - Create user account
2. GET `/api/users/{id}` - Retrieve user details
3. PUT `/api/users/{id}` - Update user profile

**Expected Load**: 200 users/sec (20% of total)

### Scenario 2: Shopping Cart Flow

**Description**: Simulate users browsing and adding items to cart

**Steps**:
1. GET `/api/inventory/products` - Browse products
2. POST `/api/carts/user/{userId}/items` - Add item to cart
3. GET `/api/carts/user/{userId}` - View cart
4. PUT `/api/carts/user/{userId}/items/{productId}` - Update quantity

**Expected Load**: 300 users/sec (30% of total)

### Scenario 3: Order Processing Flow

**Description**: Simulate users placing orders

**Steps**:
1. POST `/api/orders` - Create order
2. GET `/api/orders/{id}` - View order details
3. POST `/api/payments` - Process payment
4. POST `/api/invoices` - Generate invoice

**Expected Load**: 300 users/sec (30% of total)

### Scenario 4: Delivery Tracking Flow

**Description**: Simulate users tracking their orders

**Steps**:
1. GET `/api/delivery/tracking/{trackingNumber}` - Track delivery
2. GET `/api/delivery/user/{userId}` - View delivery history

**Expected Load**: 200 users/sec (20% of total)

---

## Tool-Specific Implementations

### 1. Apache JMeter

#### Installation

```bash
# Download JMeter
wget https://downloads.apache.org//jmeter/binaries/apache-jmeter-5.6.2.tgz
tar -xzf apache-jmeter-5.6.2.tgz
cd apache-jmeter-5.6.2/bin
./jmeter
```

#### Test Plan Configuration

**Thread Group Settings**:
- Number of Threads (Users): 1000
- Ramp-Up Period: 60 seconds
- Loop Count: Forever (or specific duration)
- Scheduler: Enabled
- Duration: 600 seconds (10 minutes)

**HTTP Request Defaults**:
- Server Name: `localhost` or API Gateway URL
- Port Number: `8080`
- Protocol: `http`
- Content Encoding: `UTF-8`

**CSV Data Set Config**:
- Filename: `test-data.csv`
- Variable Names: `userId,username,email,productId`
- Delimiter: `,`
- Recycle on EOF: True
- Stop thread on EOF: False

#### Sample JMX Test Plan

```xml
<?xml version="1.0" encoding="UTF-8"?>
<jmeterTestPlan version="1.2" properties="5.0" jmeter="5.6.2">
  <hashTree>
    <TestPlan guiclass="TestPlanGui" testclass="TestPlan" testname="E-Commerce Load Test">
      <elementProp name="TestPlan.user_defined_variables" elementType="Arguments">
        <collectionProp name="Arguments.arguments">
          <elementProp name="BASE_URL" elementType="Argument">
            <stringProp name="Argument.name">BASE_URL</stringProp>
            <stringProp name="Argument.value">http://localhost:8080</stringProp>
          </elementProp>
        </collectionProp>
      </elementProp>
    </TestPlan>
    <hashTree>
      <ThreadGroup guiclass="ThreadGroupGui" testclass="ThreadGroup" testname="User Load">
        <intProp name="ThreadGroup.num_threads">1000</intProp>
        <intProp name="ThreadGroup.ramp_time">60</intProp>
        <boolProp name="ThreadGroup.scheduler">true</boolProp>
        <stringProp name="ThreadGroup.duration">600</stringProp>
      </ThreadGroup>
      <hashTree>
        <HTTPSamplerProxy guiclass="HttpTestSampleGui" testclass="HTTPSamplerProxy" testname="Create User">
          <stringProp name="HTTPSampler.domain">${BASE_URL}</stringProp>
          <stringProp name="HTTPSampler.path">/api/users</stringProp>
          <stringProp name="HTTPSampler.method">POST</stringProp>
          <boolProp name="HTTPSampler.use_keepalive">true</boolProp>
          <elementProp name="HTTPsampler.Arguments" elementType="Arguments">
            <collectionProp name="Arguments.arguments">
              <elementProp name="" elementType="HTTPArgument">
                <boolProp name="HTTPArgument.always_encode">false</boolProp>
                <stringProp name="Argument.value">{"username":"${username}","email":"${email}","password":"password123","firstName":"Test","lastName":"User","phoneNumber":"1234567890"}</stringProp>
                <stringProp name="Argument.metadata">=</stringProp>
              </elementProp>
            </collectionProp>
          </elementProp>
        </HTTPSamplerProxy>
        <hashTree>
          <HeaderManager guiclass="HeaderPanel" testclass="HeaderManager" testname="HTTP Headers">
            <collectionProp name="HeaderManager.headers">
              <elementProp name="" elementType="Header">
                <stringProp name="Header.name">Content-Type</stringProp>
                <stringProp name="Header.value">application/json</stringProp>
              </elementProp>
            </collectionProp>
          </HeaderManager>
          <hashTree/>
        </hashTree>
      </hashTree>
    </hashTree>
  </hashTree>
</jmeterTestPlan>
```

#### Running JMeter Tests

```bash
# Command-line execution
jmeter -n -t ecommerce-load-test.jmx -l results.jtl -e -o report/

# With remote testing
jmeter -n -R server1,server2,server3 -t ecommerce-load-test.jmx -l results.jtl
```

#### Test Data CSV (test-data.csv)

```csv
userId,username,email,productId
1,user1,user1@test.com,1
2,user2,user2@test.com,2
3,user3,user3@test.com,3
...
1000,user1000,user1000@test.com,1000
```

---

### 2. k6 (Modern Load Testing)

#### Installation

```bash
# macOS
brew install k6

# Linux
sudo gpg -k
sudo gpg --keyserver hkp://keyserver.ubuntu.com --recv-keys C5AD17C747E3415A3642D57D77C6C491D6AC1D69
echo "deb https://dl.k6.io/deb stable main" | sudo tee /etc/apt/sources.list.d/k6.list
sudo apt-get update
sudo apt-get install k6

# Windows
choco install k6

# Docker
docker pull grafana/k6
```

#### Load Test Script

```javascript
// load-test.js
import http from 'k6/http';
import { check, sleep } from 'k6';
import { SharedArray } from 'k6/data';

// Load test data
const testData = new SharedArray('users', function() {
  return JSON.parse(open('./test-data.json')).users;
});

// Configuration
export let options = {
  stages: [
    { duration: '2m', target: 100 },   // Ramp up to 100 users
    { duration: '3m', target: 300 },   // Ramp up to 300 users
    { duration: '5m', target: 500 },   // Ramp up to 500 users
    { duration: '5m', target: 1000 },  // Ramp up to 1000 users
    { duration: '10m', target: 1000 }, // Stay at 1000 users
    { duration: '2m', target: 0 },     // Ramp down
  ],
  thresholds: {
    http_req_duration: ['p(95)<500', 'p(99)<1000'], // 95% under 500ms, 99% under 1s
    http_req_failed: ['rate<0.01'],                 // Error rate < 1%
    http_reqs: ['rate>500'],                       // Throughput > 500 req/s
  },
};

const BASE_URL = 'http://localhost:8080';
const HEADERS = { 'Content-Type': 'application/json' };

// Scenario 1: User Registration
export function createUser() {
  const user = testData[__VU % testData.length];
  
  let response = http.post(`${BASE_URL}/api/users`, JSON.stringify({
    username: user.username,
    email: user.email,
    password: 'password123',
    firstName: 'Test',
    lastName: 'User',
    phoneNumber: '1234567890'
  }), { headers: HEADERS });
  
  check(response, {
    'user created': (r) => r.status === 201,
    'response time < 500ms': (r) => r.timings.duration < 500,
  });
  
  return response.json('id');
}

// Scenario 2: Get User
export function getUser(userId) {
  let response = http.get(`${BASE_URL}/api/users/${userId}`, { headers: HEADERS });
  
  check(response, {
    'user retrieved': (r) => r.status === 200,
    'response time < 200ms': (r) => r.timings.duration < 200,
  });
}

// Scenario 3: Add to Cart
export function addToCart(userId, productId) {
  let response = http.post(`${BASE_URL}/api/carts/user/${userId}/items`, JSON.stringify({
    productId: productId,
    quantity: 2
  }), { headers: HEADERS });
  
  check(response, {
    'item added to cart': (r) => r.status === 200,
  });
}

// Scenario 4: Create Order
export function createOrder(userId) {
  let response = http.post(`${BASE_URL}/api/orders`, JSON.stringify({
    userId: userId,
    cartId: 1,
    shippingAddress: {
      street: '123 Main St',
      city: 'New York',
      state: 'NY',
      zipCode: '10001',
      country: 'USA'
    }
  }), { headers: HEADERS });
  
  check(response, {
    'order created': (r) => r.status === 201,
  });
  
  return response.json('id');
}

// Scenario 5: Get Products
export function getProducts() {
  let response = http.get(`${BASE_URL}/api/inventory/products`, { headers: HEADERS });
  
  check(response, {
    'products retrieved': (r) => r.status === 200,
    'response time < 300ms': (r) => r.timings.duration < 300,
  });
}

// Main test function
export default function() {
  const user = testData[__VU % testData.length];
  
  // Mix of operations
  const scenario = Math.random();
  
  if (scenario < 0.2) {
    // 20% - User registration
    const userId = createUser();
    sleep(1);
    getUser(userId);
  } else if (scenario < 0.5) {
    // 30% - Shopping cart
    addToCart(user.userId, user.productId);
    sleep(1);
  } else if (scenario < 0.8) {
    // 30% - Order processing
    const orderId = createOrder(user.userId);
    sleep(1);
  } else {
    // 20% - Product browsing
    getProducts();
    sleep(0.5);
  }
  
  sleep(Math.random() * 2 + 1); // Random think time 1-3 seconds
}
```

#### Test Data JSON (test-data.json)

```json
{
  "users": [
    {"userId": 1, "username": "user1", "email": "user1@test.com", "productId": 1},
    {"userId": 2, "username": "user2", "email": "user2@test.com", "productId": 2},
    {"userId": 3, "username": "user3", "email": "user3@test.com", "productId": 3}
  ]
}
```

#### Running k6 Tests

```bash
# Basic run
k6 run load-test.js

# With output file
k6 run --out json=results.json load-test.js

# With HTML report
k6 run --out html=report.html load-test.js

# With InfluxDB for Grafana
k6 run --out influxdb=http://localhost:8086/k6 load-test.js

# Docker run
docker run -i grafana/k6 run - <load-test.js
```

---

### 3. Gatling

#### Installation

```bash
# Download Gatling
wget https://repo1.maven.org/maven2/io/gatling/gatling-bundle/3.9.5/gatling-charts-highcharts-bundle-3.9.5-bundle.zip
unzip gatling-charts-highcharts-bundle-3.9.5-bundle.zip
cd gatling-charts-highcharts-bundle-3.9.5
```

#### Scala Load Test Script

```scala
import io.gatling.core.Predef._
import io.gatling.http.Predef._
import scala.concurrent.duration._

class ECommerceLoadTest extends Simulation {

  // HTTP Configuration
  val httpProtocol = http
    .baseUrl("http://localhost:8080")
    .acceptHeader("application/json")
    .contentTypeHeader("application/json")
    .userAgentHeader("Gatling/3.9.5")

  // Feeders for test data
  val userFeeder = csv("users.csv").circular
  val productFeeder = csv("products.csv").circular

  // Scenario 1: User Registration
  val userRegistrationScenario = scenario("User Registration")
    .feed(userFeeder)
    .exec(http("Create User")
      .post("/api/users")
      .body(StringBody("""{"username":"${username}","email":"${email}","password":"password123","firstName":"Test","lastName":"User","phoneNumber":"1234567890"}"""))
      .asJson
      .check(status.is(201))
      .check(jsonPath("$.id").saveAs("userId")))
    .pause(1, 3)
    .exec(http("Get User")
      .get("/api/users/${userId}")
      .check(status.is(200)))

  // Scenario 2: Shopping Cart
  val shoppingCartScenario = scenario("Shopping Cart")
    .feed(userFeeder)
    .feed(productFeeder)
    .exec(http("Get Products")
      .get("/api/inventory/products")
      .check(status.is(200)))
    .pause(1, 2)
    .exec(http("Add to Cart")
      .post("/api/carts/user/${userId}/items")
      .body(StringBody("""{"productId":${productId},"quantity":2}"""))
      .asJson
      .check(status.is(200)))
    .pause(1, 2)
    .exec(http("Get Cart")
      .get("/api/carts/user/${userId}")
      .check(status.is(200)))

  // Scenario 3: Order Processing
  val orderProcessingScenario = scenario("Order Processing")
    .feed(userFeeder)
    .exec(http("Create Order")
      .post("/api/orders")
      .body(StringBody("""{"userId":${userId},"cartId":1,"shippingAddress":{"street":"123 Main St","city":"New York","state":"NY","zipCode":"10001","country":"USA"}}"""))
      .asJson
      .check(status.is(201))
      .check(jsonPath("$.id").saveAs("orderId")))
    .pause(1, 2)
    .exec(http("Get Order")
      .get("/api/orders/${orderId}")
      .check(status.is(200)))
    .pause(1, 2)
    .exec(http("Process Payment")
      .post("/api/payments")
      .body(StringBody("""{"orderId":${orderId},"amount":100.00,"paymentMethod":"CREDIT_CARD","cardNumber":"4111111111111111","cardHolder":"Test User","expiryDate":"12/25","cvv":"123"}"""))
      .asJson
      .check(status.is(201)))

  // Scenario 4: Product Browsing
  val productBrowsingScenario = scenario("Product Browsing")
    .exec(http("Get All Products")
      .get("/api/inventory/products")
      .check(status.is(200)))
    .pause(1, 2)
    .exec(http("Get Product by ID")
      .get("/api/inventory/products/1")
      .check(status.is(200)))
    .pause(1, 2)
    .exec(http("Get Product by SKU")
      .get("/api/inventory/products/sku/PROD-001")
      .check(status.is(200)))

  // Load Simulation
  setUp(
    userRegistrationScenario.inject(
      rampUsersPerSec(0) to (200) during (60 seconds),
      constantUsersPerSec(200) during (300 seconds)
    ),
    shoppingCartScenario.inject(
      rampUsersPerSec(0) to (300) during (60 seconds),
      constantUsersPerSec(300) during (300 seconds)
    ),
    orderProcessingScenario.inject(
      rampUsersPerSec(0) to (300) during (60 seconds),
      constantUsersPerSec(300) during (300 seconds)
    ),
    productBrowsingScenario.inject(
      rampUsersPerSec(0) to (200) during (60 seconds),
      constantUsersPerSec(200) during (300 seconds)
    )
  )
  .protocols(httpProtocol)
  .assertions(
    global.responseTime.percentile3.lt(500), // P99 < 500ms
    global.successfulRequests.percent.greaterThan(99) // Success rate > 99%
  )
}
```

#### Test Data CSV Files

**users.csv**
```csv
userId,username,email
1,user1,user1@test.com
2,user2,user2@test.com
3,user3,user3@test.com
...
1000,user1000,user1000@test.com
```

**products.csv**
```csv
productId,sku
1,PROD-001
2,PROD-002
3,PROD-003
...
1000,PROD-1000
```

#### Running Gatling Tests

```bash
# Run simulation
./bin/gatling.sh -s ECommerceLoadTest

# With specific simulation
./bin/gatling.sh -s simulations.ECommerceLoadTest

# With custom output directory
./bin/gatling.sh -s ECommerceLoadTest -o custom-results
```

---

### 4. Locust (Python-based)

#### Installation

```bash
pip install locust
```

#### Locustfile

```python
# locustfile.py
from locust import HttpUser, task, between, events
from locust.runners import MasterRunner
import random
import json

# Test data
USERS = [
    {"userId": i, "username": f"user{i}", "email": f"user{i}@test.com", "productId": i}
    for i in range(1, 1001)
]

class ECommerceUser(HttpUser):
    wait_time = between(1, 3)
    
    def on_start(self):
        """Called when a user starts"""
        self.user_data = random.choice(USERS)
        self.headers = {"Content-Type": "application/json"}
    
    @task(3)
    def get_products(self):
        """Browse products - 30% of requests"""
        with self.client.get("/api/inventory/products", headers=self.headers, catch_response=True) as response:
            if response.status_code == 200:
                response.success()
            else:
                response.failure(f"Failed to get products: {response.status_code}")
    
    @task(2)
    def create_user(self):
        """Create new user - 20% of requests"""
        payload = {
            "username": f"testuser_{random.randint(1000, 9999)}",
            "email": f"test{random.randint(1000, 9999)}@test.com",
            "password": "password123",
            "firstName": "Test",
            "lastName": "User",
            "phoneNumber": "1234567890"
        }
        
        with self.client.post("/api/users", json=payload, headers=self.headers, catch_response=True) as response:
            if response.status_code == 201:
                response.success()
                self.user_data["userId"] = response.json().get("id")
            else:
                response.failure(f"Failed to create user: {response.status_code}")
    
    @task(2)
    def get_user(self):
        """Get user details - 20% of requests"""
        if self.user_data["userId"]:
            with self.client.get(f"/api/users/{self.user_data['userId']}", headers=self.headers, catch_response=True) as response:
                if response.status_code == 200:
                    response.success()
                else:
                    response.failure(f"Failed to get user: {response.status_code}")
    
    @task(2)
    def add_to_cart(self):
        """Add item to cart - 20% of requests"""
        if self.user_data["userId"]:
            payload = {
                "productId": self.user_data["productId"],
                "quantity": random.randint(1, 5)
            }
            
            with self.client.post(f"/api/carts/user/{self.user_data['userId']}/items", 
                                 json=payload, headers=self.headers, catch_response=True) as response:
                if response.status_code == 200:
                    response.success()
                else:
                    response.failure(f"Failed to add to cart: {response.status_code}")
    
    @task(1)
    def get_cart(self):
        """Get cart - 10% of requests"""
        if self.user_data["userId"]:
            with self.client.get(f"/api/carts/user/{self.user_data['userId']}", 
                                headers=self.headers, catch_response=True) as response:
                if response.status_code == 200:
                    response.success()
                else:
                    response.failure(f"Failed to get cart: {response.status_code}")

# Event handlers
@events.init.add_listener
def on_locust_init(environment, **kwargs):
    """Called when Locust starts"""
    print("Locust test starting...")

@events.test_stop.add_listener
def on_test_stop(environment, **kwargs):
    """Called when test stops"""
    print("Locust test stopped")
    if environment.stats.total.fail_ratio > 0.01:
        print(f"WARNING: Failure rate {environment.stats.total.fail_ratio:.2%} exceeds 1%")
```

#### Running Locust Tests

```bash
# Web UI mode
locust -f locustfile.py --host=http://localhost:8080 --users=1000 --spawn-rate=100

# Headless mode
locust -f locustfile.py --host=http://localhost:8080 --users=1000 --spawn-rate=100 --run-time=10m --headless

# With custom host
locust -f locustfile.py --host=http://api-gateway:8080 --users=1000 --spawn-rate=100 --headless

# Distributed mode (master)
locust -f locustfile.py --master --host=http://localhost:8080 --expect-workers=4

# Distributed mode (worker)
locust -f locustfile.py --worker --master-host=master-node
```

---

### 5. Apache Bench (Quick Smoke Test)

#### Installation

```bash
# Linux
sudo apt-get install apache2-utils

# macOS
brew install httpd

# Windows
# Download from Apache website
```

#### Running Apache Bench

```bash
# Basic test
ab -n 10000 -c 100 http://localhost:8080/api/users

# With POST data
ab -n 10000 -c 100 -p post-data.json -T application/json http://localhost:8080/api/users

# With authentication
ab -n 10000 -c 100 -A username:password http://localhost:8080/api/users

# With timeout
ab -n 10000 -c 100 -s 30 http://localhost:8080/api/users
```

#### POST Data File (post-data.json)

```json
{
  "username": "testuser",
  "email": "test@test.com",
  "password": "password123",
  "firstName": "Test",
  "lastName": "User",
  "phoneNumber": "1234567890"
}
```

---

## Kubernetes-Based Load Testing

### 1. Kubernetes Job for Load Testing

```yaml
# k8s/load-test-job.yaml
apiVersion: batch/v1
kind: Job
metadata:
  name: load-test
  namespace: e-commerce
spec:
  parallelism: 100
  completions: 100
  backoffLimit: 3
  template:
    spec:
      containers:
      - name: load-test
        image: curlimages/curl:7.86.0
        command: ["sh", "-c"]
        args:
        - |
          for i in {1..100}; do
            # Create user
            curl -X POST http://api-gateway:8080/api/users \
              -H "Content-Type: application/json" \
              -d "{\"username\":\"test${i}\",\"email\":\"test${i}@test.com\",\"password\":\"password123\",\"firstName\":\"Test\",\"lastName\":\"User\",\"phoneNumber\":\"1234567890\""
            
            # Get user
            curl http://api-gateway:8080/api/users/1
            
            # Get products
            curl http://api-gateway:8080/api/inventory/products
            
            sleep 0.1
          done
      restartPolicy: OnFailure
```

```bash
# Apply job
kubectl apply -f k8s/load-test-job.yaml

# Monitor job
kubectl get job load-test -n e-commerce
kubectl logs job/load-test -n e-commerce

# Delete job
kubectl delete job load-test -n e-commerce
```

### 2. Using Locust in Kubernetes

```yaml
# k8s/locust-master.yaml
apiVersion: apps/v1
kind: Deployment
metadata:
  name: locust-master
  namespace: e-commerce
spec:
  replicas: 1
  selector:
    matchLabels:
      app: locust-master
  template:
    metadata:
      labels:
        app: locust-master
    spec:
      containers:
      - name: locust
        image: locustio/locust:latest
        ports:
        - containerPort: 8089
        - containerPort: 5557
        command:
          - locust
          - -f
          - /locust/locustfile.py
          - --master
          - --host=http://api-gateway:8080
        volumeMounts:
        - name: locustfile
          mountPath: /locust
      volumes:
      - name: locustfile
        configMap:
          name: locust-config
---
apiVersion: v1
kind: Service
metadata:
  name: locust-master
  namespace: e-commerce
spec:
  selector:
    app: locust-master
  ports:
  - port: 8089
    targetPort: 8089
    name: web-ui
  - port: 5557
    targetPort: 5557
    name: master
  type: LoadBalancer
```

```yaml
# k8s/locust-worker.yaml
apiVersion: apps/v1
kind: Deployment
metadata:
  name: locust-worker
  namespace: e-commerce
spec:
  replicas: 10
  selector:
    matchLabels:
      app: locust-worker
  template:
    metadata:
      labels:
        app: locust-worker
    spec:
      containers:
      - name: locust
        image: locustio/locust:latest
        command:
          - locust
          - -f
          - /locust/locustfile.py
          - --worker
          - --master-host=locust-master
        volumeMounts:
        - name: locustfile
          mountPath: /locust
      volumes:
      - name: locustfile
        configMap:
          name: locust-config
```

```bash
# Create ConfigMap with locustfile
kubectl create configmap locust-config --from-file=locustfile.py -n e-commerce

# Deploy master and workers
kubectl apply -f k8s/locust-master.yaml
kubectl apply -f k8s/locust-worker.yaml

# Access Locust web UI
kubectl port-forward svc/locust-master 8089:8089 -n e-commerce
# Open http://localhost:8089 in browser
```

### 3. Using k6 Operator for Kubernetes

```yaml
# k8s/k6-test.yaml
apiVersion: k6.io/v1alpha1
kind: K6
metadata:
  name: load-test
  namespace: e-commerce
spec:
  parallelism: 10
  script:
    configMap:
      name: k6-script
      file: load-test.js
  arguments: --out influxdb=http://influxdb:8086/k6
```

```bash
# Create ConfigMap with k6 script
kubectl create configmap k6-script --from-file=load-test.js -n e-commerce

# Deploy k6 test
kubectl apply -f k8s/k6-test.yaml

# Monitor test
kubectl logs -f k6-load-test -n e-commerce
```

---

## Testing Strategy

### Phase 1: Baseline Testing

**Objective**: Establish performance baseline with low load

**Configuration**:
- Users: 10
- Duration: 5 minutes
- Operations: All scenarios

**Commands**:
```bash
# k6
k6 run --stage '5s:10' load-test.js

# JMeter
# Configure thread group with 10 threads, 5 minute duration
```

**Metrics to Collect**:
- Average response time
- P95, P99 response times
- Throughput (requests/second)
- Error rate
- Resource utilization (CPU, memory)

### Phase 2: Incremental Load Testing

**Objective**: Gradually increase load to identify breaking points

**Configuration**:
- Test 1: 50 users, 5 minutes
- Test 2: 100 users, 5 minutes
- Test 3: 250 users, 5 minutes
- Test 4: 500 users, 10 minutes
- Test 5: 750 users, 10 minutes
- Test 6: 1000 users, 10 minutes

**Commands**:
```bash
# k6
k6 run --stage '1m:50,5m:50' load-test.js
k6 run --stage '1m:100,5m:100' load-test.js
k6 run --stage '1m:250,5m:250' load-test.js
k6 run --stage '1m:500,10m:500' load-test.js
k6 run --stage '1m:750,10m:750' load-test.js
k6 run --stage '1m:1000,10m:1000' load-test.js
```

### Phase 3: Stress Testing

**Objective**: Push system beyond capacity to find limits

**Configuration**:
- Users: 1500, 2000, 2500
- Duration: 5 minutes each
- Monitor for system failures

**Commands**:
```bash
k6 run --stage '1m:1500,5m:1500' load-test.js
k6 run --stage '1m:2000,5m:2000' load-test.js
k6 run --stage '1m:2500,5m:2500' load-test.js
```

### Phase 4: Endurance Testing

**Objective**: Test system stability over extended period

**Configuration**:
- Users: 500
- Duration: 2-4 hours
- Monitor for memory leaks, performance degradation

**Commands**:
```bash
k6 run --stage '5m:500,2h:500' load-test.js
```

### Phase 5: Spike Testing

**Objective**: Test system's ability to handle sudden traffic spikes

**Configuration**:
- Baseline: 100 users
- Spike: 1000 users for 2 minutes
- Return to baseline

**Commands**:
```bash
k6 run --stage '5m:100,2m:1000,5m:100' load-test.js
```

---

## Metrics and Monitoring

### Key Performance Indicators

#### 1. Response Time Metrics
- **P50 (Median)**: 50% of requests complete within this time
- **P95**: 95% of requests complete within this time
- **P99**: 99% of requests complete within this time
- **Average**: Mean response time

**Targets**:
- P50: < 200ms
- P95: < 500ms
- P99: < 1000ms

#### 2. Throughput Metrics
- **Requests per Second (RPS)**: Total requests / duration
- **Concurrent Users**: Number of active users
- **Transactions per Second**: Business transactions per second

**Targets**:
- RPS: > 500 at 1000 users
- Concurrent Users: 1000

#### 3. Error Rate Metrics
- **HTTP 4xx Errors**: Client errors (bad requests)
- **HTTP 5xx Errors**: Server errors (internal errors)
- **Timeout Errors**: Requests that timed out
- **Connection Errors**: Failed to establish connection

**Targets**:
- Total Error Rate: < 1%
- HTTP 5xx: < 0.1%

#### 4. Resource Utilization Metrics

**CPU Usage**:
```bash
# Monitor CPU usage
kubectl top pods -n e-commerce
kubectl top nodes
```

**Memory Usage**:
```bash
# Monitor memory usage
kubectl top pods -n e-commerce
kubectl describe pod <pod-name> -n e-commerce
```

**Network I/O**:
```bash
# Monitor network traffic
kubectl exec -it <pod-name> -n e-commerce -- ifstat
```

#### 5. Database Metrics

**Connection Pool Usage**:
```sql
-- Check MySQL connections
SHOW STATUS LIKE 'Threads_connected';
SHOW STATUS LIKE 'Max_used_connections';
```

**Query Performance**:
```sql
-- Check slow queries
SHOW VARIABLES LIKE 'slow_query_log';
SELECT * FROM mysql.slow_log ORDER BY query_time DESC LIMIT 10;
```

#### 6. Kafka Metrics

**Consumer Lag**:
```bash
# Check consumer lag
kafka-consumer-groups --bootstrap-server kafka:9092 --describe --group order-service-group
```

**Broker Throughput**:
```bash
# Check broker metrics
kafka-run-class kafka.tools.JmxTool \
  --object-name kafka.server:type=BrokerTopicMetrics,name=MessagesInPerSec \
  --jmx-url service:jmx:rmi:///jndi/rmi://localhost:9999/jmxrmi
```

#### 7. Redis Metrics

**Hit Rate**:
```bash
# Connect to Redis
kubectl exec -it redis-0 -n e-commerce -- redis-cli

# Check info
INFO stats
```

**Connection Count**:
```bash
# Check connected clients
CLIENT LIST
```

### Monitoring Tools

#### Prometheus + Grafana

```yaml
# k8s/prometheus-deployment.yaml
apiVersion: apps/v1
kind: Deployment
metadata:
  name: prometheus
  namespace: e-commerce
spec:
  replicas: 1
  selector:
    matchLabels:
      app: prometheus
  template:
    metadata:
      labels:
        app: prometheus
    spec:
      containers:
      - name: prometheus
        image: prom/prometheus:latest
        ports:
        - containerPort: 9090
        volumeMounts:
        - name: config
          mountPath: /etc/prometheus
      volumes:
      - name: config
        configMap:
          name: prometheus-config
```

```bash
# Deploy Prometheus
kubectl apply -f k8s/prometheus-deployment.yaml

# Access Prometheus
kubectl port-forward svc/prometheus 9090:9090 -n e-commerce
```

#### Application Metrics

```yaml
# Add to application.yml
management:
  endpoints:
    web:
      exposure:
        include: health,metrics,prometheus
  metrics:
    export:
      prometheus:
        enabled: true
```

```bash
# Access metrics
curl http://localhost:8081/actuator/prometheus
```

---

## Analysis and Reporting

### Test Report Template

```markdown
# Load Test Report

## Test Summary
- **Test Date**: [Date]
- **Test Duration**: [Duration]
- **Total Users**: [Number]
- **Total Requests**: [Number]
- **Success Rate**: [Percentage]

## Performance Metrics

### Response Times
- P50: [Time]
- P95: [Time]
- P99: [Time]
- Average: [Time]

### Throughput
- Requests/Second: [Number]
- Transactions/Second: [Number]

### Error Rate
- Total Errors: [Number]
- Error Rate: [Percentage]
- Error Breakdown:
  - HTTP 4xx: [Number]
  - HTTP 5xx: [Number]
  - Timeouts: [Number]

## Resource Utilization

### CPU Usage
- Average: [Percentage]
- Peak: [Percentage]
- By Service:
  - API Gateway: [Percentage]
  - User Service: [Percentage]
  - ...

### Memory Usage
- Average: [Percentage]
- Peak: [Percentage]
- By Service:
  - API Gateway: [Percentage]
  - User Service: [Percentage]
  - ...

### Database
- Connection Pool Usage: [Percentage]
- Query Time: [Time]
- Slow Queries: [Number]

### Kafka
- Consumer Lag: [Number]
- Producer Throughput: [Number]

### Redis
- Hit Rate: [Percentage]
- Connection Count: [Number]

## Bottlenecks Identified
1. [Bottleneck 1]
2. [Bottleneck 2]
3. [Bottleneck 3]

## Recommendations
1. [Recommendation 1]
2. [Recommendation 2]
3. [Recommendation 3]

## Conclusion
[Summary of test results and overall assessment]
```

### Automated Report Generation

#### k6 HTML Report

```bash
k6 run --out html=report.html load-test.js
```

#### JMeter HTML Report

```bash
jmeter -n -t test-plan.jmx -l results.jtl -e -o report/
```

#### Gatling Report

```bash
# Gatling automatically generates HTML reports
# Located in: target/gatling/results/<timestamp>
```

---

## Best Practices

### 1. Test Design

- **Realistic Scenarios**: Simulate actual user behavior
- **Think Time**: Add realistic delays between requests
- **Data Variety**: Use diverse test data
- **Warm-up Period**: Allow system to stabilize before collecting metrics
- **Test Isolation**: Run tests in isolated environment

### 2. Test Execution

- **Gradual Ramp-up**: Increase load gradually to identify breaking points
- **Sufficient Duration**: Run tests long enough to identify memory leaks
- **Multiple Runs**: Run tests multiple times for consistency
- **Monitor Continuously**: Watch metrics during test execution
- **Stop on Critical Failures**: Halt tests if system becomes unstable

### 3. Data Management

- **Test Data**: Use separate test database
- **Data Cleanup**: Clean up test data after each run
- **Data Isolation**: Ensure test data doesn't affect production
- **Data Volume**: Use sufficient test data volume

### 4. Environment Considerations

- **Production-like**: Test in environment similar to production
- **Network Conditions**: Consider network latency and bandwidth
- **Resource Availability**: Ensure sufficient resources for testing
- **External Dependencies**: Mock external services if needed

### 5. Analysis and Reporting

- **Baseline Comparison**: Compare results against baseline
- **Trend Analysis**: Track performance over time
- **Root Cause Analysis**: Investigate performance issues
- **Actionable Insights**: Provide specific recommendations
- **Stakeholder Communication**: Share results with relevant teams

### 6. CI/CD Integration

```yaml
# .github/workflows/load-test.yml
name: Load Test

on:
  push:
    branches: [ main ]
  pull_request:
    branches: [ main ]

jobs:
  load-test:
    runs-on: ubuntu-latest
    steps:
    - uses: actions/checkout@v2
    
    - name: Install k6
      run: |
        sudo gpg -k
        sudo gpg --keyserver hkp://keyserver.ubuntu.com --recv-keys C5AD17C747E3415A3642D57D77C6C491D6AC1D69
        echo "deb https://dl.k6.io/deb stable main" | sudo tee /etc/apt/sources.list.d/k6.list
        sudo apt-get update
        sudo apt-get install k6
    
    - name: Deploy to test environment
      run: |
        # Deploy application to test environment
        kubectl apply -f k8s/
    
    - name: Wait for deployment
      run: |
        kubectl wait --for=condition=available deployment -l app -n e-commerce --timeout=300s
    
    - name: Run load test
      run: |
        k6 run --out json=results.json load-test.js
    
    - name: Upload results
      uses: actions/upload-artifact@v2
      with:
        name: load-test-results
        path: results.json
    
    - name: Check thresholds
      run: |
        # Parse results and check thresholds
        python3 check_thresholds.py results.json
```

---

## Conclusion

This load testing guide provides comprehensive approaches to test the e-commerce application with 1000 concurrent users. By following these methodologies and using the recommended tools, you can:

1. **Validate System Capacity**: Ensure the application can handle target load
2. **Identify Bottlenecks**: Find performance limitations before they affect users
3. **Optimize Performance**: Make data-driven decisions for improvements
4. **Ensure Stability**: Verify system reliability under stress
5. **Plan Capacity**: Make informed decisions about infrastructure scaling

**Recommended Tool**: k6 for its modern approach, scriptability, and excellent CI/CD integration.

**Testing Timeline**:
- Baseline testing: 1 day
- Incremental testing: 2-3 days
- Stress testing: 1 day
- Endurance testing: 1 day
- Analysis and reporting: 1 day

**Success Criteria**:
- P95 response time < 500ms at 1000 users
- Error rate < 1%
- No system crashes or data corruption
- Resource utilization < 80%
