// rollout-test.sh 가 쓰는 흉내 둘
// - app: Gateway·auth-service 처럼 헬스체크·요청 지표를 내고, SIGTERM 이면 readiness 를 내린 채 DRAIN_MS 동안 요청을 받다 닫는다
// - alb: 등록된 포트를 1초마다 두 번씩 보고 healthy 인 곳으로만(모두 unhealthy 면 전부로) 요청을 보내며, SIGTERM 이면 결과를 JSON 으로 낸다
import http from 'node:http'
import { setTimeout as sleep } from 'node:timers/promises'

function app() {
  let ready = true
  let probes = 0
  const server = http.createServer((req, res) => {
    if (req.url === '/actuator/health/readiness') {
      if (ready) probes++
      res.writeHead(ready ? 200 : 503).end()
    } else if (req.url === '/actuator/prometheus') {
      const count = (uri, n) => (n ? `http_server_requests_seconds_count{method="GET",status="200",uri="${uri}"} ${n}\n` : '')
      res.end(count('/actuator/health', 1) + count('/actuator/health/{*path}', probes))
    } else {
      res.end(process.env.VERSION)
    }
  })
  server.listen(8000)
  process.on('SIGTERM', async () => {
    ready = false
    await sleep(Number(process.env.DRAIN_MS))
    server.close()
    server.closeAllConnections()
  })
}

async function alb(ports) {
  const targets = ports.map((port) => ({ port, healthy: false, streak: 0 }))
  const result = { ok: 0, failed: 0, versions: {} }
  let running = true
  process.on('SIGTERM', () => (running = false))

  const call = async (port, path) => {
    const res = await fetch(`http://127.0.0.1:${port}${path}`, { signal: AbortSignal.timeout(2000) })
    return { ok: res.ok, body: await res.text() }
  }
  const check = async (target) => {
    while (running) {
      const up = await call(target.port, '/actuator/health/readiness').then((r) => r.ok, () => false)
      target.streak = up === target.healthy ? 0 : target.streak + 1
      if (target.streak === 2) Object.assign(target, { healthy: up, streak: 0 })
      await sleep(1000)
    }
  }
  const load = async () => {
    while (!targets.some((t) => t.healthy)) await sleep(100)
    console.error('ready')
    for (let i = 0; running; i++) {
      const healthy = targets.filter((t) => t.healthy)
      const pool = healthy.length ? healthy : targets
      const res = await call(pool[i % pool.length].port, '/').catch(() => ({ ok: false }))
      if (res.ok) {
        result.ok++
        result.versions[res.body] = (result.versions[res.body] ?? 0) + 1
      } else result.failed++
      await sleep(20)
    }
  }
  await Promise.all([...targets.map(check), load()])
  console.log(JSON.stringify(result))
}

const [role, ...args] = process.argv.slice(2)
if (role === 'app') app()
else await alb(args.map(Number))
