import { useState, type FormEvent } from 'react'
import { Box, ChevronRight, Factory, Gauge, Plus, Search, Thermometer, Timer, Waves } from 'lucide-react'
import { Link, useParams, useSearchParams } from 'react-router-dom'
import { Area, AreaChart, CartesianGrid, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts'
import { ApiError, api, date, label, params, queryClient, readout, useApi,
  type Machine, type MachineType, type Metadata, type Page, type Sample } from './api'
import { BackLink, Drawer, PageTitle, Panel, Pager, State, Status } from './ui'

const types: MachineType[] = ['CNC', 'PRESS', 'PUMP', 'CONVEYOR', 'ROBOT']
const statuses = ['OPERATIONAL', 'WARNING', 'CRITICAL', 'MAINTENANCE', 'OFFLINE']

export function EquipmentTable({ machines, compact = false }: { machines: Machine[]; compact?: boolean }) {
  return <div className="table-scroll"><table><thead><tr><th>Equipment</th><th>Production line</th><th>Status</th>
    <th>Temperature</th><th>Vibration</th>{!compact && <th>Utilisation</th>}<th>Last seen</th><th aria-label="Details" />
  </tr></thead><tbody>
    {machines.map(machine => <tr key={machine.metadata.id}>
      <td><Link className="equipment-name" to={'/equipment/' + machine.metadata.id}>
        <span className="machine-icon"><Box size={17} /></span><span><strong>{machine.metadata.name}</strong>
          <small>{machine.metadata.id} · {machine.metadata.machineType}</small></span></Link></td>
      <td>{machine.metadata.productionLine}</td><td><Status value={machine.status} /></td>
      <td className="number">{readout(machine.temperature, '°C')}</td>
      <td className="number">{readout(machine.vibration, 'mm/s', 2)}</td>
      {!compact && <td className="number">{readout(machine.utilisation, '%', 0)}</td>}
      <td className="nowrap">{date(machine.lastEventAt)}</td>
      <td><Link className="icon-button subtle" to={'/equipment/' + machine.metadata.id}
        aria-label={'View ' + machine.metadata.name}><ChevronRight size={16} /></Link></td>
    </tr>)}
  </tbody></table></div>
}

export function Equipment({ admin }: { admin: boolean }) {
  const [url, setUrl] = useSearchParams()
  const [create, setCreate] = useState(false)
  const search = url.get('search') || ''
  const type = url.get('type') || ''
  const status = url.get('status') || ''
  const line = url.get('line') || ''
  const sort = url.get('sort') || 'NAME'
  const page = Number(url.get('page') || '0')
  const list = useApi<Page<Machine>>('/equipment' + params({ search, type, status, line, sort, page, size: 12 }), 5000)
  function filter(key: string, value: string) {
    const next = new URLSearchParams(url)
    if (value) next.set(key, value)
    else next.delete(key)
    if (key !== 'page') next.delete('page')
    setUrl(next, { replace: true })
  }
  return <>
    <PageTitle title="Equipment" description="Monitor machine health and manage registered assets.">
      {admin && <button className="button primary" onClick={() => setCreate(true)}><Plus size={17} />Register equipment</button>}
    </PageTitle>
    <Panel title="Equipment registry">
      <div className="filters">
        <label className="search-field"><Search size={17} /><input value={search} onChange={e => filter('search', e.target.value)}
          aria-label="Search equipment" placeholder="Search equipment…" maxLength={100} /></label>
        <select aria-label="Machine type" value={type} onChange={e => filter('type', e.target.value)}>
          <option value="">All machine types</option>{types.map(t => <option key={t}>{t}</option>)}</select>
        <select aria-label="Machine status" value={status} onChange={e => filter('status', e.target.value)}>
          <option value="">All statuses</option>{statuses.map(s => <option key={s} value={s}>{label(s)}</option>)}</select>
        <input aria-label="Production line" placeholder="Production line" value={line} maxLength={80}
          onChange={e => filter('line', e.target.value)} />
        <select aria-label="Sort equipment" value={sort} onChange={e => filter('sort', e.target.value)}>
          <option value="NAME">Name</option><option value="LINE">Production line</option><option value="RECENT">Last seen</option></select>
      </div>
      <State pending={list.isPending} error={list.error} retry={() => void list.refetch()}
        empty={list.data?.items.length === 0 ? 'No equipment matches these filters.' : undefined} />
      {!!list.data?.items.length && <EquipmentTable machines={list.data.items} />}
      {list.data && <Pager result={list.data} onPage={p => filter('page', String(p))} />}
    </Panel>
    {create && <EquipmentForm close={() => setCreate(false)} />}
  </>
}

export function EquipmentForm({ existing, close }: { existing?: Metadata; close: () => void }) {
  const [error, setError] = useState<Error | null>(null)
  const [saving, setSaving] = useState(false)
  async function save(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const fields = new FormData(event.currentTarget)
    setSaving(true)
    setError(null)
    try {
      await api('/equipment' + (existing ? '/' + existing.id : ''), {
        method: existing ? 'PUT' : 'POST',
        body: JSON.stringify({ ...Object.fromEntries(fields.entries()),
          id: String(fields.get('id')).trim().toUpperCase(), revision: existing?.revision, serviceMode: fields.has('serviceMode') }),
      })
      await queryClient.invalidateQueries()
      close()
    } catch (issue) {
      setError(issue instanceof Error ? issue : new Error('Unable to save equipment'))
    } finally { setSaving(false) }
  }
  const field = (name: string) => error instanceof ApiError && error.fields?.[name] ? <small className="field-error">{error.fields[name]}</small> : null
  return <Drawer title={existing ? 'Edit equipment' : 'Register equipment'} close={close}>
    <form className="form" onSubmit={save}>
      <label>Machine identifier<input name="id" required maxLength={40} minLength={2} pattern="[A-Za-z0-9][A-Za-z0-9\-]{1,39}"
        title="2–40 letters, numbers or hyphens" readOnly={!!existing} defaultValue={existing?.id} placeholder="CNC-201" />{field('id')}</label>
      <label>Equipment name<input name="name" required maxLength={100} defaultValue={existing?.name} />{field('name')}</label>
      <label>Machine type<select name="machineType" defaultValue={existing?.machineType || 'CNC'}>
        {types.map(t => <option key={t}>{t}</option>)}</select></label>
      <label>Production line<input name="productionLine" required maxLength={80} defaultValue={existing?.productionLine} />{field('productionLine')}</label>
      <label>Location<input name="location" required maxLength={120} defaultValue={existing?.location} />{field('location')}</label>
      <label>Installation date<input type="date" name="installedOn" required max={new Date().toISOString().slice(0, 10)}
        defaultValue={existing?.installedOn} />{field('installedOn')}</label>
      <label className="check"><input name="serviceMode" type="checkbox" defaultChecked={existing?.serviceMode} />Under maintenance</label>
      <State error={error} />
      <div className="form-actions"><button type="button" className="button" onClick={close}>Cancel</button>
        <button type="submit" className="button primary" disabled={saving}>{saving ? 'Saving…' : 'Save equipment'}</button></div>
    </form>
  </Drawer>
}

const periods = { '15 min': 15, '1 hour': 60, '24 hours': 1440 }
export function TelemetryChart({ machineId, toolbar }: { machineId: string; toolbar?: React.ReactNode }) {
  const [period, setPeriod] = useState<keyof typeof periods>('15 min')
  const [signal, setSignal] = useState<'temperature' | 'vibration' | 'utilisation'>('temperature')
  const minutes = periods[period]
  const sample = useApi<Sample[]>('/equipment/' + machineId + '/telemetry' + params({
    minutes, averaged: period === '15 min' ? undefined : 'true', limit: 600,
  }), 5000, !!machineId)
  const records = sample.data || []
  const newest = records.at(-1)
  const shading = signal === 'temperature' ? '#e97439' : signal === 'vibration' ? '#7560ca' : '#228568'
  const unit = signal === 'temperature' ? '°C' : signal === 'vibration' ? 'mm/s' : '%'
  return <Panel title="Telemetry trends" subtitle={(newest?.synthetic ? 'Synthetic sensor measurements' : 'Equipment sensor measurements') +
      (period === '15 min' ? '' : ' · time-bucket averages')}
    action={toolbar} className="trend-panel">
    <div className="chart-toolbar">
      <div className="segments" aria-label="Sensor measurement">
        {(['temperature', 'vibration', 'utilisation'] as const).map(item =>
          <button key={item} aria-pressed={signal === item} onClick={() => setSignal(item)}>{label(item)}</button>)}
      </div>
      <select aria-label="Telemetry time range" value={period} onChange={e => {
        setPeriod(e.target.value as keyof typeof periods)
      }}>{Object.keys(periods).map(p => <option key={p}>{p}</option>)}</select>
    </div>
    <State pending={sample.isPending && !!machineId} error={sample.error} retry={() => void sample.refetch()}
      empty={!sample.isPending && records.length === 0 || !machineId ? 'No telemetry is available for this range.' : undefined} />
    {records.length > 0 && <>
      <div className="chart-reading"><strong>{readout(newest?.[signal], unit, signal === 'vibration' ? 2 : 1)}</strong>
        <span><i style={{ background: shading }} />{label(signal)}</span></div>
      <div className="chart" role="img" aria-label={label(signal) + ' over time in ' + unit}>
        <ResponsiveContainer width="100%" height={183}>
          <AreaChart data={records} margin={{ top: 10, left: -19, right: 12, bottom: 1 }}>
            <defs><linearGradient id="signal-fill" x1="0" x2="0" y1="0" y2="1">
              <stop offset="0%" stopColor={shading} stopOpacity={0.20} /><stop offset="100%" stopColor={shading} stopOpacity={0.02} />
            </linearGradient></defs>
            <CartesianGrid vertical={false} stroke="#e9edf0" strokeDasharray="4 4" />
            <XAxis dataKey="timestamp" axisLine={false} tickLine={false} tickMargin={9} minTickGap={36}
              tickFormatter={value => new Date(value).toLocaleTimeString('en-GB', { hour: '2-digit', minute: '2-digit' })} />
            <YAxis axisLine={false} tickLine={false} tickMargin={6} allowDecimals={signal === 'vibration'}
              domain={signal === 'utilisation' ? [0, 100] : ['auto', 'auto']} />
            <Tooltip labelFormatter={value => date(String(value))} formatter={value => [String(value) + ' ' + unit, label(signal)]} />
            <Area type="linear" dataKey={signal} stroke={shading} strokeWidth={2.1} fill="url(#signal-fill)" isAnimationActive={false} />
          </AreaChart>
        </ResponsiveContainer>
      </div>
    </>}
  </Panel>
}

export function EquipmentDetail({ admin }: { admin: boolean }) {
  const { id = '' } = useParams()
  const [edit, setEdit] = useState(false)
  const machine = useApi<Machine>('/equipment/' + id, 5000, !!id)
  const history = useApi<{ id: string; title: string; priority: string; completedAt: string }[]>(
    '/equipment/' + id + '/maintenance-history', 10_000, !!id)
  const readings = machine.data
  return <>
    <BackLink to="/equipment">Equipment registry</BackLink>
    <State pending={machine.isPending} error={machine.error} retry={() => void machine.refetch()} />
    {readings && <>
      <PageTitle title={readings.metadata.name} description={readings.metadata.id + ' · ' + readings.metadata.location}>
        <Status value={readings.status} />{admin && <button className="button" onClick={() => setEdit(true)}>Edit equipment</button>}
      </PageTitle>
      <div className="metric-grid">
        {([{ icon: Thermometer, value: readout(readings.temperature, '°C'), name: 'Temperature' },
          { icon: Waves, value: readout(readings.vibration, 'mm/s', 2), name: 'Vibration' },
          { icon: Gauge, value: readout(readings.utilisation, '%', 0), name: 'Utilisation' },
          { icon: Timer, value: readout(readings.operatingHours, 'h', 1), name: 'Operating hours' }]).map(item =>
          <div className="metric" key={item.name}><div className="metric-title"><item.icon size={17} />{item.name}</div>
            <strong>{item.value}</strong></div>)}
      </div>
      <div className="feature-grid"><TelemetryChart machineId={id} />
        <Panel title="Asset information"><dl className="asset-details">
          <div><dt><Factory size={16} />Production line</dt><dd>{readings.metadata.productionLine}</dd></div>
          <div><dt>Machine type</dt><dd>{readings.metadata.machineType}</dd></div>
          <div><dt>Installation date</dt><dd>{readings.metadata.installedOn}</dd></div>
          <div><dt>Rotational speed</dt><dd>{readout(readings.rpm, 'rpm', 0)}</dd></div>
          <div><dt>Last telemetry</dt><dd>{date(readings.lastEventAt)}</dd></div>
          <div><dt>Data source</dt><dd>{readings.synthetic === null ? '—' : readings.synthetic ? 'Synthetic' : 'Sensor'}</dd></div>
        </dl></Panel>
      </div>
      <Panel title="Maintenance history">
        <State pending={history.isPending} error={history.error} empty={history.data?.length === 0 ? 'No completed work recorded.' : undefined} />
        {!!history.data?.length && <ul className="simple-list">{history.data.map(item => <li key={item.id}>
          <strong>{item.title}</strong><span>{label(item.priority)} · {date(item.completedAt)}</span></li>)}</ul>}
      </Panel>
      {edit && <EquipmentForm existing={readings.metadata} close={() => setEdit(false)} />}
    </>}
  </>
}
