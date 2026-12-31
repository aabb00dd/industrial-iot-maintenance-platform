import { useState } from 'react'
import { Bell, Check, ChevronRight, ClipboardPlus } from 'lucide-react'
import { Link } from 'react-router-dom'
import { api, date, label, params, queryClient, useApi, type Alert, type Audit, type Page } from './api'
import { Drawer, PageTitle, Panel, Pager, State, Status } from './ui'

export function AlertList({ alerts }: { alerts: Alert[] }) {
  return <ul className="alert-list">{alerts.map(alert => <li key={alert.id}>
    <Link to={'/alerts?focus=' + alert.id}><span className={'alert-icon ' + alert.severity.toLowerCase()}><Bell size={16} /></span>
      <span className="alert-copy"><strong>{label(alert.rule)}</strong><small>{alert.equipmentName}</small>
        <span className="alert-detail">{alert.detail}</span></span><ChevronRight size={16} className="alert-arrow" /></Link>
  </li>)}</ul>
}

import { useSearchParams } from 'react-router-dom'

export function Alerts({ canMaintain }: { canMaintain: boolean }) {
  const [url, setUrl] = useSearchParams()
  const [scope, setScope] = useState('ACTIVE')
  const [severity, setSeverity] = useState('')
  const [page, setPage] = useState(0)
  const [error, setError] = useState<Error | null>(null)
  const [busy, setBusy] = useState(false)
  const focused = url.get('focus')
  const byFocus = useApi<Alert>('/alerts/' + focused, 5000, !!focused)
  const list = useApi<Page<Alert>>('/alerts' + params({ scope, severity, page, size: 15 }), 5000)
  const focusedAlert = byFocus.data
  const trail = useApi<Audit[]>('/alerts/' + focused + '/history', 5000, !!focused)
  function show(id: string | null) {
    setError(null)
    setUrl(id ? { focus: id } : {})
  }
  async function act(id: string, action: string) {
    setBusy(true)
    setError(null)
    try {
      await api('/alerts/' + id + '/' + action, { method: 'POST' })
      await queryClient.invalidateQueries()
    } catch (issue) { setError(issue instanceof Error ? issue : new Error('Unable to update alert')) }
    finally { setBusy(false) }
  }
  return <>
    <PageTitle title="Alerts" description="Review condition incidents, acknowledge alerts and track their resolution." />
    <Panel title="Condition incidents">
      <div className="filters split"><div className="segments">
        {['ACTIVE', 'RESOLVED', 'ALL'].map(scopeOption => <button key={scopeOption} aria-pressed={scope === scopeOption}
          onClick={() => { setScope(scopeOption); setPage(0) }}>{label(scopeOption)}</button>)}</div>
        <select aria-label="Alert severity" value={severity} onChange={event => { setSeverity(event.target.value); setPage(0) }}>
          <option value="">All severities</option><option value="CRITICAL">Critical</option><option value="WARNING">Warning</option></select>
      </div>
      <State pending={list.isPending} error={list.error} retry={() => void list.refetch()}
        empty={list.data?.items.length === 0 ? 'No alerts match these filters.' : undefined} />
      {!!list.data?.items.length && <div className="table-scroll"><table><thead><tr><th>Condition</th><th>Equipment</th>
        <th>Severity</th><th>State</th><th>Opened</th><th aria-label="Details" /></tr></thead><tbody>
        {list.data.items.map(alert => <tr key={alert.id}><td><button className="plain-button" onClick={() => show(alert.id)}>
          <strong>{label(alert.rule)}</strong><small>{alert.detail}</small></button></td><td>{alert.equipmentName}</td>
          <td><Status value={alert.severity} /></td><td>{alert.resolvedAt ? 'Resolved' : alert.clearedAt ? 'Condition cleared' :
            alert.acknowledgedAt ? 'Acknowledged' : 'New'}</td><td className="nowrap">{date(alert.openedAt)}</td>
          <td><button className="icon-button subtle" onClick={() => show(alert.id)} aria-label={'Open ' + label(alert.rule)}><ChevronRight size={16} /></button></td></tr>)}
      </tbody></table></div>}
      {list.data && <Pager result={list.data} onPage={setPage} />}
    </Panel>
    {focused && <Drawer title={focusedAlert ? label(focusedAlert.rule) : 'Alert details'} close={() => show(null)}>
      <div className="drawer-body">
        <State pending={byFocus.isPending} error={byFocus.error} />
        {focusedAlert && <>
          <div className="inline-group"><Status value={focusedAlert.severity} /><span>{date(focusedAlert.openedAt)}</span></div>
          <p>{focusedAlert.detail}</p><Link className="text-link" to={'/equipment/' + focusedAlert.equipmentId}>{focusedAlert.equipmentName}</Link>
          <div className="inline-group drawer-actions">
            {!focusedAlert.acknowledgedAt && !focusedAlert.resolvedAt && <button className="button" disabled={busy}
              onClick={() => void act(focusedAlert.id, 'acknowledge')}><Check size={16} />Acknowledge</button>}
            {canMaintain && focusedAlert.clearedAt && !focusedAlert.resolvedAt && <button className="button primary"
              disabled={busy} onClick={() => void act(focusedAlert.id, 'resolve')}>Resolve alert</button>}
            {canMaintain && <Link className="button" to={'/work-orders?' + params({
              alert: focusedAlert.id, equipment: focusedAlert.equipmentId, title: label(focusedAlert.rule),
            }).slice(1)}><ClipboardPlus size={16} />Create work order</Link>}
          </div>
          <State error={error} />
          <h3>Alert activity</h3>
          <State pending={trail.isPending} error={trail.error} empty={trail.data?.length === 0 ? 'No activity recorded.' : undefined} />
          <ol className="timeline">{trail.data?.map((row, i) => <li key={i}><strong>{label(row.action)}</strong>
            <small>{row.actor} · {date(row.occurredAt)}</small></li>)}</ol>
        </>}
      </div>
    </Drawer>}
  </>
}
