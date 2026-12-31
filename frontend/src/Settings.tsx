import { useState, type FormEvent } from 'react'
import { ExternalLink } from 'lucide-react'
import { api, queryClient, useApi, type Rules } from './api'
import { PageTitle, Panel, State } from './ui'

const fields = [
  { key: 'tempWarning', title: 'Temperature warning (°C)', min: -59, max: 399 },
  { key: 'tempCritical', title: 'Temperature critical (°C)', min: -58, max: 400 },
  { key: 'vibrationWarning', title: 'Vibration warning (mm/s)', min: .1, max: 99 },
  { key: 'vibrationCritical', title: 'Vibration critical (mm/s)', min: .2, max: 100 },
  { key: 'minUtilisation', title: 'Minimum utilisation (%)', min: 0, max: 100 },
  { key: 'staleSeconds', title: 'Missing telemetry after (s)', min: 15, max: 86400 },
] as const

export function Settings() {
  const rules = useApi<Rules[]>('/thresholds')
  return <>
    <PageTitle title="Settings" description="Configure monitoring limits by machine type and manage access.">
      <a className="button" href="/auth/admin/forgewatch/console/" target="_blank" rel="noreferrer">Manage users <ExternalLink size={15} /></a>
    </PageTitle>
    <State pending={rules.isPending} error={rules.error} />
    <div className="settings-grid">{rules.data?.map(item => <RuleForm key={JSON.stringify(item)} item={item} />)}</div>
  </>
}

function RuleForm({ item }: { item: Rules }) {
  const [error, setError] = useState<Error | null>(null)
  const [saving, setSaving] = useState(false)
  async function save(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const fields = new FormData(event.currentTarget)
    setSaving(true)
    setError(null)
    try {
      await api('/thresholds/' + item.machineType, { method: 'PUT',
        body: JSON.stringify(Object.fromEntries([...fields].map(([key, value]) => [key, Number(value)]))) })
      await queryClient.invalidateQueries({ queryKey: ['/thresholds'] })
    } catch (issue) { setError(issue instanceof Error ? issue : new Error('Unable to save thresholds')) }
    finally { setSaving(false) }
  }
  return <Panel title={item.machineType}><form className="form" onSubmit={save}>
    <div className="form-grid">{fields.map(field => <label key={field.key}>{field.title}<input name={field.key}
      type="number" step={field.key === 'staleSeconds' ? 1 : 'any'} min={field.min} max={field.max} required defaultValue={item[field.key]} /></label>)}</div>
    <State error={error} /><div className="form-actions"><button className="button primary" disabled={saving}>Save thresholds</button></div>
  </form></Panel>
}
