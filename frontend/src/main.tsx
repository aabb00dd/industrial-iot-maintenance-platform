import { useState, type FormEvent } from 'react'
import { createRoot } from 'react-dom/client'
import { QueryClientProvider } from '@tanstack/react-query'
import { BrowserRouter, Link, NavLink, Navigate, Route, Routes, useLocation, useNavigate } from 'react-router-dom'
import { Bell, CalendarDays, ClipboardList, FlaskConical, Gauge, Layers3, LogOut, Menu, Search, Settings as SettingsIcon, X } from 'lucide-react'
import { identity, label, queryClient, useApi, type User } from './api'
import { Brand, State } from './ui'
import { Overview } from './Overview'
import { Equipment, EquipmentDetail } from './Equipment'
import { Alerts } from './Alerts'
import { Orders, Schedule } from './Maintenance'
import { Settings } from './Settings'
import './style.css'

const items = [
  { path: '/', text: 'Overview', icon: Gauge }, { path: '/equipment', text: 'Equipment', icon: Layers3 },
  { path: '/alerts', text: 'Alerts', icon: Bell }, { path: '/work-orders', text: 'Work orders', icon: ClipboardList },
  { path: '/schedule', text: 'Schedule', icon: CalendarDays }, { path: '/settings', text: 'Settings', icon: SettingsIcon },
]

function Login({ issue, pending = false }: { issue?: string; pending?: boolean }) {
  const [error, setError] = useState(issue)
  return <main className="login-screen"><div className="login-frame"><Brand />
    <div className="login-card"><h1>Industrial monitoring</h1>
      <p>Sign in to view equipment, conditions and maintenance activity.</p>
      <State pending={pending} error={error ? new Error(error) : null} />
      {!pending && <button className="button primary" onClick={() => void identity.login()
        .catch(() => setError('Sign-in is temporarily unavailable.'))}>Sign in to ForgeWatch</button>}
    </div>
  </div></main>
}

function Console() {
  const who = useApi<User>('/me')
  const [menu, setMenu] = useState(false)
  const [search, setSearch] = useState('')
  const location = useLocation()
  const navigate = useNavigate()
  const person = who.data
  const admin = person?.roles.includes('administrator') ?? false
  const canMaintain = admin || (person?.roles.includes('technician') ?? false)
  const visible = items.filter(item => item.path === '/settings' ? admin :
    item.path === '/schedule' || item.path === '/work-orders' ? canMaintain : true)
  const segment = '/' + location.pathname.split('/')[1]
  function find(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    navigate('/equipment?search=' + encodeURIComponent(search))
    setSearch('')
  }
  return <div className="shell">
    <a className="skip" href="#content">Skip to content</a>
    {menu && <button className="nav-scrim" aria-label="Close navigation" onClick={() => setMenu(false)} />}
    <aside className={'nav ' + (menu ? 'nav-open' : '')}>
      <Link to="/" className="brand-link" aria-label="ForgeWatch overview" onClick={() => setMenu(false)}><Brand /></Link>
      <nav aria-label="Main navigation">
        {visible.map((item, index) => <NavLink key={item.path} to={item.path} end={item.path === '/'}
          className={index === 3 || item.path === '/settings' ? 'nav-section' : undefined} onClick={() => setMenu(false)}>
          <item.icon size={19} /><span>{item.text}</span></NavLink>)}
      </nav>
      <div className="nav-bottom">
        <div className="environment"><span className="environment-icon"><FlaskConical size={17} /></span>
          <div><strong>Simulation environment</strong><small>Synthetic telemetry</small></div></div>
        {person && <div className="profile"><span className="avatar">{person.username.slice(0, 2).toUpperCase()}</span>
          <span><strong>{person.username}</strong><small>{person.roles.map(label).join(', ')}</small></span>
          <button className="icon-button" aria-label="Sign out" title="Sign out"
            onClick={() => void identity.logout({ redirectUri: window.location.origin })}><LogOut size={17} /></button></div>}
      </div>
    </aside>
    <div className="workspace">
      <header className="top"><div className="breadcrumbs">
        <button className="icon-button mobile-menu" aria-label={menu ? 'Close navigation' : 'Open navigation'} onClick={() => setMenu(!menu)}>
          {menu ? <X size={21} /> : <Menu size={21} />}</button>
        <span>Operations</span><i>/</i><strong>{items.find(item => item.path === segment)?.text || 'Console'}</strong>
      </div>
        <form className="top-search" onSubmit={find}><Search size={16} /><input aria-label="Find equipment"
          placeholder="Find equipment…" value={search} onChange={event => setSearch(event.target.value)} maxLength={100} /></form>
        <Link className="icon-button top-bell" to="/alerts" aria-label="Open condition alerts" title="Condition alerts"><Bell size={18} /></Link>
      </header>
      <main id="content" className="content" tabIndex={-1}>
        <State pending={who.isPending} error={who.error} retry={() => void who.refetch()} />
        {person && <Routes>
          <Route path="/" element={<Overview />} />
          <Route path="/equipment" element={<Equipment admin={admin} />} />
          <Route path="/equipment/:id" element={<EquipmentDetail admin={admin} />} />
          <Route path="/alerts" element={<Alerts canMaintain={canMaintain} />} />
          {canMaintain && <>
            <Route path="/work-orders" element={<Orders admin={admin} username={person.username} />} />
            <Route path="/schedule" element={<Schedule />} />
          </>}
          {admin && <Route path="/settings" element={<Settings />} />}
          <Route path="*" element={<Navigate to="/" replace />} />
        </Routes>}
      </main>
    </div>
  </div>
}

const root = createRoot(document.getElementById('root')!)
root.render(<Login pending />)
identity.init({ onLoad: 'check-sso', pkceMethod: 'S256', checkLoginIframe: false }).then(authenticated => {
  root.render(authenticated ? <QueryClientProvider client={queryClient}><BrowserRouter><Console /></BrowserRouter></QueryClientProvider> : <Login />)
}).catch(() => root.render(<Login issue="The identity provider could not be reached. Try reloading this page." />))
