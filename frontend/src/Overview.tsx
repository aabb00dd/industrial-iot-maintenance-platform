import { useState } from 'react'
import { Activity, BellRing, ClipboardList, Layers3, TriangleAlert } from 'lucide-react'
import { Link } from 'react-router-dom'
import { useApi, type Machine, type Overview as OverviewData, type Page } from './api'
import { AlertList } from './Alerts'
import { EquipmentTable, TelemetryChart } from './Equipment'
import { Live, PageTitle, Panel, State, TextLink } from './ui'

export function Overview() {
  const overview = useApi<OverviewData>('/overview', 5000)
  const fleet = useApi<Page<Machine>>('/equipment?size=6&sort=LINE', 5000)
  const [picked, setPicked] = useState('')
  const machines = fleet.data?.items || []
  const tracked = picked || machines.find(machine => machine.metadata.id === 'PRS-204')?.metadata.id || machines[0]?.metadata.id || ''
  const data = overview.data
  const metrics = [
    { icon: Layers3, label: 'Total equipment', value: data?.equipment.total, tone: 'neutral',
      detail: data ? data.equipment.maintenance + ' under maintenance · ' + data.equipment.offline + ' offline' : '—' },
    { icon: Activity, label: 'Operational', value: data?.equipment.operational, tone: 'green',
      detail: data?.equipment.total ? Math.round(data.equipment.operational / data.equipment.total * 100) + '% of registered equipment' : 'No equipment registered' },
    { icon: BellRing, label: 'Active alerts', value: data?.activeAlerts, tone: 'orange',
      detail: data ? data.criticalAlerts + ' critical alerts' : '—' },
    { icon: ClipboardList, label: 'Open work orders', value: data?.openOrders, tone: 'blue',
      detail: data ? data.overdueOrders + ' past deadline' : '—' },
  ]
  return <>
    <PageTitle title="Operations overview" description="Monitor equipment health, telemetry and maintenance activity.">
      <Live connecting={overview.isError || fleet.isError} />
    </PageTitle>
    <State error={overview.error} pending={overview.isPending} retry={() => void overview.refetch()} />
    <div className="metric-grid">{metrics.map(metric => <div className="metric" key={metric.label}>
      <div className="metric-title"><span className={'metric-icon ' + metric.tone}><metric.icon size={18} /></span>{metric.label}</div>
      <strong>{metric.value ?? '—'}</strong><small>{metric.detail}</small>
    </div>)}</div>
    <div className="feature-grid">
      <TelemetryChart machineId={tracked} toolbar={<select aria-label="Telemetry equipment" value={tracked}
        onChange={event => setPicked(event.target.value)}>{machines.map(machine => <option key={machine.metadata.id}
          value={machine.metadata.id}>{machine.metadata.name}</option>)}</select>} />
      <Panel title="Active alerts" subtitle="Conditions requiring attention" action={<Link className="icon-button subtle"
        aria-label="Open alerts" to="/alerts"><TriangleAlert size={18} /></Link>}>
        <State pending={overview.isPending} empty={data?.recentAlerts.length === 0 ? 'No active alerts.' : undefined} />
        {!!data?.recentAlerts.length && <AlertList alerts={data.recentAlerts} />}
        <div className="panel-footer"><TextLink to="/alerts">View all alerts</TextLink></div>
      </Panel>
    </div>
    <Panel title="Equipment status" subtitle="Recent readings from registered equipment"
      action={<TextLink to="/equipment">View all equipment</TextLink>}>
      <State pending={fleet.isPending} error={fleet.error} retry={() => void fleet.refetch()}
        empty={fleet.data?.items.length === 0 ? 'No equipment registered.' : undefined} />
      {!!machines.length && <EquipmentTable machines={machines} compact />}
    </Panel>
  </>
}
