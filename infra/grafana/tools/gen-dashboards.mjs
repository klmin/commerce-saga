// 대시보드 생성기 (후속 17, ADR 0029). 손으로 고치지 말고 이 파일을 고친 뒤 다시 만든다:
//   node infra/grafana/tools/gen-dashboards.mjs
// infra/grafana/dashboards/ 에 쓰고, 차트 사본(deploy/helm/commerce-saga/files/observability/)에도 같은 내용을 쓴다.
// 개요 대시보드(commerce-saga.json, 경보·Saga 한눈에)는 손으로 만든 것 그대로 두고, 여기서는 자세히 보는 대시보드 셋을 만든다
//   service-detail : 서비스 하나 (HTTP·Kafka 리스너·DB·JVM·로그·trace)
//   kafka-saga     : 메시지 흐름 (토픽 처리량·lag·리스너 처리 시간·outbox·DLT·Saga 단계)
//   order-trace    : 주문 id 하나로 trace·로그 따라가기
// 메트릭은 Micrometer(/actuator/prometheus, 라벨 service), trace·로그는 OpenTelemetry agent(resource.service.name)
import { writeFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const ROOT = join(dirname(fileURLToPath(import.meta.url)), '..', '..', '..');
const OUT = [join(ROOT, 'infra/grafana/dashboards'), join(ROOT, 'deploy/helm/commerce-saga/files/observability')];

const PROM = { type: 'prometheus', uid: 'prometheus' };
const LOKI = { type: 'loki', uid: 'loki' };
const TEMPO = { type: 'tempo', uid: 'tempo' };

// ───────────── 패널 도우미 ─────────────

function builder() {
  let id = 1;
  let y = 0;
  let x = 0;
  let rowH = 0;
  const panels = [];
  const place = (p, w, h) => {
    if (x + w > 24) {
      y += rowH;
      x = 0;
      rowH = 0;
    }
    p.id = id++;
    p.gridPos = { h, w, x, y };
    x += w;
    rowH = Math.max(rowH, h);
    panels.push(p);
  };
  return {
    panels,
    row(title) {
      if (x > 0) {
        y += rowH;
        x = 0;
        rowH = 0;
      }
      panels.push({ type: 'row', title, id: id++, collapsed: false, gridPos: { h: 1, w: 24, x: 0, y }, panels: [] });
      y += 1;
    },
    add(p, w, h) {
      place(p, w, h);
    },
  };
}

const prom = (expr, legend = '', extra = {}) => ({ datasource: PROM, expr, legendFormat: legend, refId: '', ...extra });

function withRefs(targets) {
  return targets.map((t, i) => ({ ...t, refId: String.fromCharCode(65 + i) }));
}

function timeseries(title, targets, { unit = 'short', description, stack = false, min } = {}) {
  return {
    type: 'timeseries',
    title,
    description,
    datasource: PROM,
    targets: withRefs(targets),
    fieldConfig: {
      defaults: {
        unit,
        min,
        custom: { lineWidth: 1, fillOpacity: stack ? 30 : 10, showPoints: 'never', stacking: { mode: stack ? 'normal' : 'none' } },
      },
      overrides: [],
    },
    options: { legend: { displayMode: 'list', placement: 'bottom' }, tooltip: { mode: 'multi', sort: 'desc' } },
  };
}

function stat(title, expr, { unit = 'short', description, thresholds, decimals } = {}) {
  return {
    type: 'stat',
    title,
    description,
    datasource: PROM,
    targets: withRefs([prom(expr)]),
    fieldConfig: {
      defaults: {
        unit,
        decimals,
        color: { mode: 'thresholds' },
        thresholds: { mode: 'absolute', steps: thresholds ?? [{ color: 'green', value: null }] },
      },
      overrides: [],
    },
    options: { reduceOptions: { calcs: ['lastNotNull'] }, colorMode: 'value', graphMode: 'area', textMode: 'value' },
  };
}

function bargauge(title, expr, legend, { unit = 'short', description } = {}) {
  return {
    type: 'bargauge',
    title,
    description,
    datasource: PROM,
    targets: withRefs([prom(expr, legend, { instant: true })]),
    fieldConfig: { defaults: { unit, color: { mode: 'continuous-GrYlRd' } }, overrides: [] },
    options: { orientation: 'horizontal', displayMode: 'gradient', reduceOptions: { calcs: ['lastNotNull'] }, showUnfilled: true },
  };
}

function promTable(title, expr, { description, renames = {} } = {}) {
  return {
    type: 'table',
    title,
    description,
    datasource: PROM,
    targets: withRefs([prom(expr, '', { instant: true, format: 'table' })]),
    transformations: [{ id: 'organize', options: { excludeByName: { Time: true }, renameByName: renames } }],
    fieldConfig: { defaults: {}, overrides: [] },
    options: { showHeader: true },
  };
}

function traces(title, query, { description, limit = 20 } = {}) {
  return {
    type: 'table',
    title,
    description,
    datasource: TEMPO,
    targets: [{ datasource: TEMPO, refId: 'A', queryType: 'traceql', query, limit, tableType: 'traces' }],
    fieldConfig: { defaults: {}, overrides: [] },
    options: { showHeader: true },
  };
}

function logs(title, expr, { description } = {}) {
  return {
    type: 'logs',
    title,
    description,
    datasource: LOKI,
    targets: [{ datasource: LOKI, refId: 'A', expr, queryType: 'range' }],
    options: { showTime: true, wrapLogMessage: true, sortOrder: 'Descending', enableLogDetails: true, dedupStrategy: 'none' },
  };
}

function lokiTimeseries(title, expr, legend, { description } = {}) {
  return {
    type: 'timeseries',
    title,
    description,
    datasource: LOKI,
    targets: [{ datasource: LOKI, refId: 'A', expr, legendFormat: legend, queryType: 'range' }],
    fieldConfig: { defaults: { unit: 'short', custom: { drawStyle: 'bars', fillOpacity: 60, stacking: { mode: 'normal' } } }, overrides: [] },
    options: { legend: { displayMode: 'list', placement: 'bottom' }, tooltip: { mode: 'multi' } },
  };
}

function text(content, title = '') {
  return { type: 'text', title, options: { mode: 'markdown', content } };
}

function dashboard({ uid, title, description, tags, templating = [], panels, refresh = '10s', links = [] }) {
  return {
    uid,
    title,
    description,
    tags: ['commerce-saga', ...tags],
    editable: true,
    schemaVersion: 39,
    refresh,
    time: { from: 'now-30m', to: 'now' },
    timezone: 'browser',
    graphTooltip: 1,
    templating: { list: templating },
    annotations: { list: [] },
    links: [
      { type: 'dashboards', tags: ['commerce-saga'], asDropdown: true, title: '대시보드', includeVars: false, keepTime: true },
      ...links,
    ],
    panels,
  };
}

const serviceVar = {
  name: 'service',
  label: '서비스',
  type: 'query',
  datasource: PROM,
  query: { query: 'label_values(up{job="services"}, service)', refId: 'service' },
  definition: 'label_values(up{job="services"}, service)',
  refresh: 2,
  sort: 1,
  current: { text: 'order-service', value: 'order-service' },
};

const uriVar = {
  name: 'uri',
  label: 'API',
  type: 'query',
  datasource: PROM,
  query: { query: 'label_values(http_server_requests_seconds_count{service="$service", uri!~"/actuator.*"}, uri)', refId: 'uri' },
  definition: 'label_values(http_server_requests_seconds_count{service="$service", uri!~"/actuator.*"}, uri)',
  refresh: 2,
  sort: 1,
  includeAll: true,
  allValue: '.*',
  current: { text: 'All', value: '$__all' },
};

// ───────────── 1. 서비스 상세 ─────────────

function serviceDetail() {
  // HTTP: actuator 는 빼고, API 변수(정규식)로 거른다. :regex 가 / 를 \/ 로 바꾸므로 백틱 문자열로 감싼다
  const H = 'service="$service", uri!~"/actuator.*", uri=~`${uri:regex}`';
  const HA = 'service="$service", uri!~"/actuator.*"';
  const S = 'service="$service"';
  const b = builder();

  b.row('개요');
  b.add(stat('초당 요청 수', `sum(rate(http_server_requests_seconds_count{${H}}[1m]))`, { unit: 'reqps', decimals: 1 }), 4, 4);
  b.add(stat('5xx 비율', `(sum(rate(http_server_requests_seconds_count{${H}, outcome="SERVER_ERROR"}[5m])) or vector(0)) / clamp_min(sum(rate(http_server_requests_seconds_count{${H}}[5m])), 1e-9)`,
    { unit: 'percentunit', decimals: 2, thresholds: [{ color: 'green', value: null }, { color: 'orange', value: 0.01 }, { color: 'red', value: 0.05 }] }), 4, 4);
  b.add(stat('응답 시간 p95', `histogram_quantile(0.95, sum by (le) (rate(http_server_requests_seconds_bucket{${H}}[5m])))`,
    { unit: 's', thresholds: [{ color: 'green', value: null }, { color: 'orange', value: 0.5 }, { color: 'red', value: 1 }] }), 4, 4);
  b.add(stat('응답 시간 p99', `histogram_quantile(0.99, sum by (le) (rate(http_server_requests_seconds_bucket{${H}}[5m])))`,
    { unit: 's', thresholds: [{ color: 'green', value: null }, { color: 'orange', value: 1 }, { color: 'red', value: 3 }] }), 4, 4);
  b.add(stat('힙 사용률', `max(sum by (instance) (jvm_memory_used_bytes{${S}, area="heap"}) / sum by (instance) (jvm_memory_max_bytes{${S}, area="heap"} > 0))`,
    { unit: 'percentunit', thresholds: [{ color: 'green', value: null }, { color: 'orange', value: 0.75 }, { color: 'red', value: 0.9 }] }), 4, 4);
  b.add(stat('떠 있는 인스턴스', `count(up{job="services", ${S}} == 1) or vector(0)`,
    { thresholds: [{ color: 'red', value: null }, { color: 'green', value: 1 }] }), 4, 4);

  b.row('HTTP');
  b.add(timeseries('상태 코드별 초당 요청', [prom(`sum by (status) (rate(http_server_requests_seconds_count{${H}}[1m]))`, '{{status}}')], { unit: 'reqps', stack: true }), 12, 8);
  b.add(timeseries('응답 시간 (p50·p95·p99)', [
    prom(`histogram_quantile(0.5, sum by (le) (rate(http_server_requests_seconds_bucket{${H}}[5m])))`, 'p50'),
    prom(`histogram_quantile(0.95, sum by (le) (rate(http_server_requests_seconds_bucket{${H}}[5m])))`, 'p95'),
    prom(`histogram_quantile(0.99, sum by (le) (rate(http_server_requests_seconds_bucket{${H}}[5m])))`, 'p99'),
  ], { unit: 's' }), 12, 8);
  b.add(bargauge('요청 많은 API (5분)', `topk(10, sum by (method, uri) (increase(http_server_requests_seconds_count{${HA}}[5m])) > 0)`, '{{method}} {{uri}}'), 8, 9);
  b.add(bargauge('느린 API p95 (5분)', `topk(10, histogram_quantile(0.95, sum by (method, uri, le) (rate(http_server_requests_seconds_bucket{${HA}}[5m]))) > 0)`, '{{method}} {{uri}}', { unit: 's' }), 8, 9);
  b.add(bargauge('5xx 많은 API (5분)', `topk(10, sum by (method, uri) (increase(http_server_requests_seconds_count{${HA}, outcome="SERVER_ERROR"}[5m])) > 0)`, '{{method}} {{uri}}'), 8, 9);

  b.row('Kafka 리스너 (받은 메시지 처리)');
  b.add(timeseries('초당 처리 (성공·실패)', [
    prom(`sum(rate(spring_kafka_listener_seconds_count{${S}, error="none"}[1m]))`, '성공'),
    prom(`sum(rate(spring_kafka_listener_seconds_count{${S}, error!="none"}[1m]))`, '실패(재시도·DLT 로)'),
  ], { unit: 'ops', description: '리스너 호출 한 번 = 메시지 하나 (재고 커맨드 묶음은 커맨드마다, ADR 0027). 실패는 KafkaErrorHandlingConfig 가 재시도하거나 DLT 로 보낸다' }), 8, 8);
  b.add(timeseries('평균 처리 시간', [
    prom(`sum(rate(spring_kafka_listener_seconds_sum{${S}}[1m])) / sum(rate(spring_kafka_listener_seconds_count{${S}}[1m]))`, '평균'),
    prom(`max(spring_kafka_listener_seconds_max{${S}})`, '최대'),
  ], { unit: 's' }), 8, 8);
  b.add(timeseries('컨슈머 lag (이 서비스 그룹)', [prom(`sum by (topic) (kafka_consumergroup_lag_sum{consumergroup="$service"})`, '{{topic}}')],
    { description: '컨슈머 그룹 id = 서비스 이름. kafka-exporter 가 브로커 기준으로 잰다(서비스가 죽어 있어도 보인다)' }), 8, 8);

  b.row('DB (HikariCP)');
  b.add(timeseries('커넥션 (사용 중·쉬는 중·대기)', [
    prom(`sum(hikaricp_connections_active{${S}})`, '사용 중'),
    prom(`sum(hikaricp_connections_idle{${S}})`, '쉬는 중'),
    prom(`sum(hikaricp_connections_pending{${S}})`, '대기'),
    prom(`max(hikaricp_connections_max{${S}})`, '최대'),
  ]), 8, 8);
  b.add(timeseries('커넥션 얻는 시간', [
    prom(`sum(rate(hikaricp_connections_acquire_seconds_sum{${S}}[1m])) / sum(rate(hikaricp_connections_acquire_seconds_count{${S}}[1m]))`, '평균'),
    prom(`max(hikaricp_connections_acquire_seconds_max{${S}})`, '최대'),
  ], { unit: 's', description: '풀이 모자라면 여기부터 오른다. 재고 행 락 대기는 trace 의 SQL span 에서 본다' }), 8, 8);
  b.add(timeseries('커넥션 쓰는 시간', [
    prom(`sum(rate(hikaricp_connections_usage_seconds_sum{${S}}[1m])) / sum(rate(hikaricp_connections_usage_seconds_count{${S}}[1m]))`, '평균'),
    prom(`max(hikaricp_connections_usage_seconds_max{${S}})`, '최대'),
  ], { unit: 's', description: '커넥션을 빌려 돌려줄 때까지 = 트랜잭션 길이에 가깝다' }), 8, 8);

  b.row('JVM');
  b.add(timeseries('힙 (풀별)', [prom(`sum by (id) (jvm_memory_used_bytes{${S}, area="heap"})`, '{{id}}')], { unit: 'bytes', stack: true }), 8, 8);
  b.add(timeseries('GC 로 멈춘 시간 비율', [prom(`sum by (action, cause) (rate(jvm_gc_pause_seconds_sum{${S}}[1m]))`, '{{action}} ({{cause}})')], { unit: 'percentunit' }), 8, 8);
  b.add(timeseries('CPU·스레드', [
    prom(`max(process_cpu_usage{${S}})`, '프로세스 CPU'),
  ], { unit: 'percentunit' }), 4, 8);
  b.add(timeseries('스레드', [
    prom(`sum(jvm_threads_live_threads{${S}})`, '살아 있음'),
    prom(`sum(jvm_threads_states_threads{${S}, state="blocked"})`, 'blocked'),
  ]), 4, 8);

  b.row('로그 (Loki)');
  b.add(lokiTimeseries('레벨별 로그 수', 'sum by (severity_text) (count_over_time({service_name="$service"} [$__interval]))', '{{severity_text}}'), 24, 6);
  b.add(logs('WARN·ERROR 로그', '{service_name="$service"} | severity_text=~"WARN|ERROR"',
    { description: 'trace 안에서 찍은 로그는 trace_id 가 있어 Tempo 로 바로 간다' }), 24, 10);

  b.row('trace (Tempo, OpenTelemetry agent)');
  b.add(traces('오류 trace', '{ resource.service.name = "$service" && status = error }',
    { description: '예외로 끝난 span 이 있는 trace. 4xx 는 서버가 정상으로 거절한 것이라 오류가 아니다' }), 12, 9);
  b.add(traces('느린 요청 (1초 이상)', '{ resource.service.name = "$service" && kind = server && duration > 1s }'), 12, 9);
  b.add(traces('느린 SQL (100ms 이상)', '{ resource.service.name = "$service" && (span.db.system != nil || span.db.system.name != nil) && duration > 100ms }',
    { description: 'agent 의 JDBC span(속성 db.system, semconv 안정판이면 db.system.name). 재고 행 락 대기(ADR 0027)·느린 조회가 여기 보인다' }), 12, 9);
  b.add(traces('느린 메시지 처리 (500ms 이상)', '{ resource.service.name = "$service" && kind = consumer && duration > 500ms }'), 12, 9);

  return dashboard({
    uid: 'commerce-service-detail',
    title: '서비스 상세',
    description: '서비스 하나의 HTTP·Kafka 리스너·DB·JVM·로그·trace (후속 17)',
    tags: ['service'],
    templating: [serviceVar, uriVar],
    panels: b.panels,
  });
}

// ───────────── 2. Kafka·Saga 흐름 ─────────────

function kafkaSaga() {
  const b = builder();
  // 업무 토픽: 커맨드·응답·이벤트·CDC (DLT·내부 토픽 제외)
  const BIZ = 'topic=~"[a-z]+[.](command|reply|events)|product[.]cdc[.].+", topic!~".+[.]DLT"';

  b.row('토픽');
  b.add(timeseries('토픽별 초당 메시지 (들어온 것)', [prom(`sum by (topic) (rate(kafka_topic_partition_current_offset{${BIZ}}[1m]))`, '{{topic}}')],
    { unit: 'ops', description: '파티션 끝 오프셋의 증가 = 발행된 메시지 수 (kafka-exporter)' }), 12, 9);
  // kafka_consumergroup_lag 는 한 번도 커밋하지 않은 파티션을 -1 로 내보내 합이 실제보다 작아진다 → 그 파티션을 뺀 _sum (경보 ConsumerLagHigh 와 같다)
  b.add(timeseries('그룹·토픽별 lag', [prom('sum by (consumergroup, topic) (kafka_consumergroup_lag_sum)', '{{consumergroup}} ← {{topic}}')],
    { description: '0 에 붙어 있어야 한다. 오르기만 하면 그 그룹이 멈췄거나 따라가지 못한다' }), 12, 9);
  b.add(promTable('파티션별 lag (0 이 아닌 것)', 'sum by (consumergroup, topic, partition) (kafka_consumergroup_lag) > 0',
    { description: '주문 id 가 키라 같은 주문은 같은 파티션. 한 파티션만 밀리면 그 파티션의 한 메시지가 막고 있다(재시도 중)', renames: { Value: 'lag' } }), 8, 8);
  b.add(timeseries('서비스별 리스너 처리 시간 (평균)', [
    prom('sum by (service) (rate(spring_kafka_listener_seconds_sum[1m])) / sum by (service) (rate(spring_kafka_listener_seconds_count[1m]))', '{{service}}'),
  ], { unit: 's' }), 8, 8);
  b.add(timeseries('서비스별 리스너 실패 (재시도·DLT 로)', [
    prom('sum by (service) (rate(spring_kafka_listener_seconds_count{error!="none"}[1m]))', '{{service}}'),
  ], { unit: 'ops' }), 8, 8);

  b.row('outbox·DLT');
  b.add(timeseries('outbox 미발행 행 (스케줄러 모드)', [prom('max by (service) (commerce_outbox_pending_rows)', '{{service}}')],
    { description: 'Debezium 모드는 넣고 바로 지워 늘 0. 스케줄러 모드에서 쌓이면 relay 가 멈췄다' }), 8, 8);
  b.add(timeseries('replication slot WAL 적체 (Debezium 모드)', [prom('max by (service) (commerce_outbox_replication_slot_lag_bytes)', '{{service}}')], { unit: 'bytes' }), 8, 8);
  b.add(timeseries('DLT 로 간 메시지 (5분)', [prom('sum by (topic) (increase(kafka_topic_partition_current_offset{topic=~".+[.]DLT"}[5m])) > 0', '{{topic}}')],
    { description: '처리할 수 없는 메시지. scripts/dlt.sh 로 보고 다시 보낸다 (ADR 0012)' }), 8, 8);

  b.row('주문 Saga');
  b.add(timeseries('진행 중 Saga (단계별)', [prom('sum by (state) (commerce_saga_active)', '{{state}}')], { stack: true }), 8, 8);
  b.add(timeseries('단계 타임아웃 재전송·포기 (5분)', [
    prom('sum(increase(commerce_saga_timeout_resends_total[5m]))', '재전송'),
    prom('sum(increase(commerce_saga_timeout_give_ups_total[5m]))', '포기(보상 시작)'),
  ]), 8, 8);
  b.add(timeseries('Saga 시작~끝 (p95, 결과별)', [
    prom('histogram_quantile(0.95, sum by (le, result) (rate(commerce_saga_duration_seconds_bucket[5m])))', '{{result}}'),
  ], { unit: 's' }), 8, 8);
  b.add(traces('최근 끝까지 간 주문 Saga', '{ resource.service.name = "order-service" && kind = consumer && span.messaging.destination.name =~ ".+[.]reply" }',
    { description: '응답을 받은 trace. 열면 HTTP 요청 → 커맨드 → 응답 → 다음 커맨드가 한 trace 로 이어진다(ADR 0013)', limit: 15 }), 24, 9);

  return dashboard({
    uid: 'commerce-kafka-saga',
    title: 'Kafka·Saga 흐름',
    description: '토픽 처리량·lag·리스너 처리 시간·outbox·DLT·Saga 단계 (후속 17)',
    tags: ['kafka'],
    panels: b.panels,
  });
}

// ───────────── 3. 주문 하나 따라가기 ─────────────

function orderTrace() {
  const b = builder();
  b.add(text([
    '주문 id(UUID)를 위 칸에 넣는다. 화면의 주문 상세 주소나 `GET /orders` 응답의 `orderId`.',
    '',
    '- **trace**: 리스너 span 의 메시지 키(`messaging.kafka.message.key`)·재전송/보정 span 의 `order.id` 로 찾는다. 행을 누르면 서비스를 지나간 순서가 보인다',
    '- **로그**: 본문에 주문 id 가 있는 모든 서비스의 로그. trace_id 가 있으면 Tempo 로 바로 간다',
    '- Saga 단계 기록은 `GET /orders/{id}/saga` (관리자 화면 주문 상세)',
  ].join('\n')), 24, 5);
  b.add(traces('이 주문의 trace', '{ span.messaging.kafka.message.key = "$orderId" || span.order.id = "$orderId" }', { limit: 20 }), 24, 8);
  b.add(traces('이 주문의 오류 span', '{ (span.messaging.kafka.message.key = "$orderId" || span.order.id = "$orderId") && status = error } || ({ span.messaging.kafka.message.key = "$orderId" || span.order.id = "$orderId" } >> { status = error })',
    { description: '주문 처리 span 자신이나 그 아래에서 오류로 끝난 span (예외·5xx). >> 는 아래 span 만 돌려주므로 처리 span 자신의 오류를 따로 더한다', limit: 20 }), 24, 6);
  b.add(logs('이 주문의 로그 (모든 서비스)', '{service_name=~".+"} |= "$orderId"'), 24, 14);

  return dashboard({
    uid: 'commerce-order-trace',
    title: '주문 하나 따라가기',
    description: '주문 id 로 trace·로그를 모아 본다 (후속 17)',
    tags: ['trace'],
    refresh: '',
    templating: [{
      name: 'orderId',
      label: '주문 id',
      type: 'textbox',
      query: '',
      current: { text: '', value: '' },
    }],
    panels: b.panels,
  });
}

for (const d of [serviceDetail(), kafkaSaga(), orderTrace()]) {
  const name = d.uid.replace(/^commerce-/, '') + '.json';
  for (const dir of OUT) {
    writeFileSync(join(dir, name), JSON.stringify(d, null, 2) + '\n');
  }
  console.log('wrote', name);
}
