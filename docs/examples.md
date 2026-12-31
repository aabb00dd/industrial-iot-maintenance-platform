# API and Kafka examples

Open [Swagger UI](http://localhost:3000/swagger-ui/index.html) for the running REST contract.

The verification tools obtain short-lived development tokens from local Keycloak. From the repository directory, set the shell variable without printing the token:

~~~bash
TOKEN=$(PYTHONPATH=scripts python3 -c 'from verify import token; print(token("operator", "DEMO_OPERATOR_PASSWORD"))')
curl --fail --silent --show-error -H "Authorization: Bearer $TOKEN" \
  'http://localhost:3000/api/equipment?type=CNC&sort=LINE&page=0&size=10'
curl --fail --silent --show-error -H "Authorization: Bearer $TOKEN" \
  'http://localhost:3000/api/equipment/CNC-101/telemetry?minutes=15&limit=120'
curl --fail --silent --show-error -H "Authorization: Bearer $TOKEN" \
  'http://localhost:3000/api/alerts?scope=ACTIVE'
unset TOKEN
~~~

A Kafka record on telemetry.v1 has key CNC-101 and a JSON value conforming to the [event schema](telemetry.schema.json). Replace the timestamp with the current UTC time for a live test. The verification script produces input with valid current timestamps automatically.

~~~json
{
  "eventId": "c1e3cc6b-7208-4831-bda5-8acde1b5b173",
  "machineId": "CNC-101",
  "timestamp": "2026-03-16T08:30:12Z",
  "temperature": 87.6,
  "vibration": 2.7,
  "utilisation": 79,
  "operatingHours": 3201.8,
  "rpm": 1680,
  "synthetic": true,
  "schemaVersion": 1
}
~~~

Re-publishing the same ID leaves one telemetry row. Replaying a different ID with an older timestamp writes a historical point and preserves the current equipment state. Invalid messages are forwarded to telemetry.v1.dlt with Kafka source metadata.
