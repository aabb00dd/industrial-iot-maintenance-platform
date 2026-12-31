import { useState, type FormEvent } from 'react'
import { CalendarDays, ChevronLeft, ChevronRight, ClipboardList, Plus } from 'lucide-react'
import { Link, useSearchParams } from 'react-router-dom'
import { api, date, label, params, queryClient, useApi,
  type Audit, type Machine, type Order, type OrderStatus, type Page, type Priority, type Technician } from './api'
import { Drawer, PageTitle, Panel, Pager, State, Status } from './ui'

const priorities: Priority[] = ['LOW', 'NORMAL', 'HIGH', 'URGENT']
const transitions: Record<OrderStatus, OrderStatus[]> = {
  OPEN: ['OPEN', 'SCHEDULED', 'CANCELLED'], SCHEDULED: ['SCHEDULED', 'IN_PROGRESS', 'CANCELLED'],
  IN_PROGRESS: ['IN_PROGRESS', 'COMPLETED', 'SCHEDULED', 'CANCELLED'], COMPLETED: [], CANCELLED: [],
}
const toLocalInput = (value?: string | null) => {
  if (!value) return ''
  const parsed = new Date(value)
  return new Date(parsed.getTime() - parsed.getTimezoneOffset() * 60_000).toISOString().slice(0, 16)
}

export function Orders({ admin, username }: { admin: boolean; username: string }) {
  const [url, setUrl] = useSearchParams()
  const [status, setStatus] = useState('')
  const [page, setPage] = useState(0)
  const [create, setCreate] = useState(false)
  const opened = url.get('id')
  const linkedAlert = url.get('alert')
  const list = useApi<Page<Order>>('/work-orders' + params({ status, page, size: 15 }), 5000)
  const order = useApi<Order>('/work-orders/' + opened, 0, !!opened)
  function close() { setCreate(false); setUrl({}) }
  return <>
    <PageTitle title="Work orders" description="Plan maintenance, assign technicians and track service activity.">
      <button className="button primary" onClick={() => { setUrl({}); setCreate(true) }}><Plus size={17} />Create work order</button>
    </PageTitle>
    <Panel title={admin ? 'Maintenance work queue' : 'Assigned work orders'}>
      <div className="filters"><select aria-label="Work order status" value={status}
        onChange={event => { setStatus(event.target.value); setPage(0) }}>
        <option value="">All statuses</option>{Object.keys(transitions).map(item =>
          <option key={item} value={item}>{label(item)}</option>)}</select></div>
      <State pending={list.isPending} error={list.error} retry={() => void list.refetch()}
        empty={list.data?.items.length === 0 ? 'No work orders match these filters.' : undefined} />
      {!!list.data?.items.length && <div className="table-scroll"><table><thead><tr><th>Work order</th><th>Equipment</th>
        <th>Priority</th><th>Status</th><th>Technician</th><th>Deadline</th><th aria-label="Details" /></tr></thead><tbody>
        {list.data.items.map(item => <tr key={item.id}><td><Link className="equipment-name" to={'/work-orders?id=' + item.id}>
          <span className="machine-icon"><ClipboardList size={17} /></span><span><strong>{item.title}</strong>
            <small>{item.id.slice(0, 8).toUpperCase()}</small></span></Link></td>
          <td>{item.equipmentName}</td><td><Status value={item.priority} /></td><td><Status value={item.status} /></td>
          <td>{item.technician || 'Unassigned'}{item.supportTechnician ? ' + ' + item.supportTechnician : ''}</td>
          <td className="nowrap">{date(item.dueAt)}</td><td><Link className="icon-button subtle" aria-label={'Open ' + item.title}
            to={'/work-orders?id=' + item.id}><ChevronRight size={16} /></Link></td></tr>)}
      </tbody></table></div>}
      {list.data && <Pager result={list.data} onPage={setPage} />}
    </Panel>
    {(create || linkedAlert) && <OrderForm close={close} admin={admin} username={username}
      alertId={linkedAlert} equipmentId={url.get('equipment')} title={url.get('title')} />}
    {opened && (order.data ? <OrderForm key={opened + ':' + order.data.version} order={order.data} close={close}
      admin={admin} username={username} reload={() => void order.refetch()} /> :
      <Drawer title="Work order" close={close}><State pending={order.isPending} error={order.error} /></Drawer>)}
  </>
}

export function scheduleError(scheduled: string, due: string) {
  return scheduled && due && new Date(due) < new Date(scheduled) ? 'Deadline must follow the scheduled time.' : ''
}

function OrderForm({ order, close, admin, username, alertId, equipmentId, title, reload }: {
  order?: Order; close: () => void; admin: boolean; username: string; alertId?: string | null;
  equipmentId?: string | null; title?: string | null; reload?: () => void
}) {
  const [machine, setMachine] = useState(equipmentId || '')
  const assets = useApi<Page<Machine>>('/equipment' + params({ search: machine, size: 20 }), 0, !order && !equipmentId)
  const technicians = useApi<Technician[]>('/technicians', 0, admin)
  const audit = useApi<Audit[]>('/work-orders/' + order?.id + '/history', 5000, !!order)
  const [error, setError] = useState<Error | null>(null)
  const [saving, setSaving] = useState(false)
  const [status, setStatus] = useState<OrderStatus>(order?.status ?? 'OPEN')
  const editable = !order || transitions[order.status].length > 0
  async function save(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const fields = new FormData(event.currentTarget)
    const scheduled = String(fields.get('scheduledFor') || '')
    const due = String(fields.get('dueAt') || '')
    const validation = scheduleError(scheduled, due)
    if (validation) { setError(new Error(validation)); return }
    const changes = {
      priority: fields.get('priority') || order?.priority || 'NORMAL',
      technician: admin ? fields.get('technician') || null : order?.technician || username,
      supportTechnician: admin ? fields.get('supportTechnician') || null : order?.supportTechnician || null,
      scheduledFor: scheduled ? new Date(scheduled).toISOString() : null,
      dueAt: due ? new Date(due).toISOString() : null,
    }
    setSaving(true)
    setError(null)
    try {
      await api('/work-orders' + (order ? '/' + order.id : ''), {
        method: order ? 'PUT' : 'POST',
        body: JSON.stringify(order ? { ...changes, version: order.version, status, note: fields.get('note') } :
          { ...changes, equipmentId: equipmentId || fields.get('equipmentId'), alertId,
            title: fields.get('title'), description: fields.get('description') }),
      })
      await queryClient.invalidateQueries()
      close()
    } catch (issue) { setError(issue instanceof Error ? issue : new Error('Unable to save work order')) }
    finally { setSaving(false) }
  }
  return <Drawer title={order?.title || 'Create work order'} close={close}>
    {order && <div className="drawer-body work-intro"><div className="inline-group"><Status value={order.status} />
      <Link to={'/equipment/' + order.equipmentId} className="text-link">{order.equipmentName}</Link></div>
      <p>{order.description}</p></div>}
    {editable && <form className="form" onSubmit={save}>
      {!order && <>
        {equipmentId ? <label>Equipment<input readOnly value={equipmentId} /></label> :
          <><label>Find equipment<input value={machine} onChange={event => setMachine(event.target.value)} placeholder="Search by machine ID or name" /></label>
            <label>Equipment<select name="equipmentId" aria-label="Equipment" required defaultValue=""><option value="">Choose equipment</option>
              {assets.data?.items.map(asset => <option key={asset.metadata.id} value={asset.metadata.id}>
                {asset.metadata.name} · {asset.metadata.id}</option>)}</select></label>
            <State error={assets.error} /></>}
        <label>Title<input name="title" defaultValue={title || undefined} required maxLength={140} /></label>
        <label>Description<textarea name="description" required maxLength={3000} rows={3} /></label>
      </>}
      <div className="form-grid">
        {(!order || admin) && <label>Priority<select name="priority" defaultValue={order?.priority || 'NORMAL'}>
          {priorities.map(item => <option key={item} value={item}>{label(item)}</option>)}</select></label>}
        {order && <label>Status<select aria-label="Status" value={status} onChange={event => setStatus(event.target.value as OrderStatus)}>
          {transitions[order.status].map(item => <option key={item} value={item}>{label(item)}</option>)}</select></label>}
      </div>
      {admin && <>
        <State error={technicians.error} />
        <div className="form-grid">{([{ name: 'technician', title: 'Technician', selected: order?.technician },
          { name: 'supportTechnician', title: 'Support technician', selected: order?.supportTechnician }]).map(field =>
          <label key={field.name}>{field.title}<select name={field.name} aria-label={field.title} defaultValue={field.selected || ''}>
            <option value="">Unassigned</option>
            {field.selected && !technicians.data?.some(person => person.username === field.selected) &&
              <option value={field.selected}>{field.selected}</option>}
            {technicians.data?.map(person => <option key={person.username} value={person.username}>
              {person.firstName} {person.lastName}</option>)}</select></label>)}</div>
      </>}
      <div className="form-grid">
        <label>Scheduled for<input type="datetime-local" name="scheduledFor" defaultValue={toLocalInput(order?.scheduledFor)} /></label>
        <label>Deadline<input type="datetime-local" name="dueAt" defaultValue={toLocalInput(order?.dueAt)} /></label>
      </div>
      {order && <label>Service notes<textarea name="note" rows={3} maxLength={2200} required={status === 'COMPLETED'} /></label>}
      <State error={error} retry={reload} />
      <div className="form-actions"><button type="button" className="button" onClick={close}>Cancel</button>
        <button className="button primary" type="submit" disabled={saving}>{saving ? 'Saving…' : 'Save work order'}</button></div>
    </form>}
    {order && <div className="drawer-body"><h3>Work order activity</h3>
      <State pending={audit.isPending} error={audit.error} empty={audit.data?.length === 0 ? 'No activity recorded.' : undefined} />
      <ol className="timeline">{audit.data?.map((row, index) => <li key={index}><strong>{label(row.action)}</strong>
        <small>{row.actor} · {date(row.occurredAt)}</small>{row.note && <p>{row.note}</p>}</li>)}</ol>
    </div>}
  </Drawer>
}

export function Schedule() {
  const [offset, setOffset] = useState(0)
  const now = new Date()
  const from = new Date(now.getFullYear(), now.getMonth(), now.getDate() - (now.getDay() + 6) % 7 + offset * 7)
  const days = Array.from({ length: 7 }, (_, i) => new Date(from.getFullYear(), from.getMonth(), from.getDate() + i))
  const end = new Date(from.getFullYear(), from.getMonth(), from.getDate() + 7)
  const [page, setPage] = useState(0)
  const orders = useApi<Page<Order>>('/work-orders' + params({ from: from.toISOString(), to: end.toISOString(), size: 50, page }), 10_000)
  return <>
    <PageTitle title="Maintenance schedule" description="Review scheduled work and technician assignments by week." />
    <Panel title={from.toLocaleDateString('en-GB', { day: 'numeric', month: 'long' }) + ' – ' +
      days[6].toLocaleDateString('en-GB', { day: 'numeric', month: 'long', year: 'numeric' })}
      action={<div className="inline-group"><button className="icon-button" aria-label="Previous week"
        onClick={() => { setOffset(offset - 1); setPage(0) }}><ChevronLeft size={17} /></button>
        <button className="button button-sm" onClick={() => { setOffset(0); setPage(0) }}>This week</button>
        <button className="icon-button" aria-label="Next week" onClick={() => { setOffset(offset + 1); setPage(0) }}><ChevronRight size={17} /></button></div>}>
      <State pending={orders.isPending} error={orders.error} />
      <div className="calendar">{days.map(day => <section key={day.toISOString()} className={day.toDateString() === now.toDateString() ? 'today' : ''}>
        <h3><span>{day.toLocaleDateString('en-GB', { weekday: 'short' })}</span>{day.getDate()}</h3>
        {orders.data?.items.filter(order => order.scheduledFor && new Date(order.scheduledFor).toDateString() === day.toDateString())
          .map(order => <Link key={order.id} to={'/work-orders?id=' + order.id}>
            <CalendarDays size={14} /><span><strong>{order.title}</strong><small>{date(order.scheduledFor)} · {order.technician}</small></span>
          </Link>)}
      </section>)}</div>
      {orders.data?.total === 0 && <State empty="No work orders are scheduled for this week." />}
      {orders.data && orders.data.total > 50 && <Pager result={orders.data} onPage={setPage} />}
    </Panel>
  </>
}
