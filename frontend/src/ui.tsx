import { useEffect, useRef, type ReactNode } from 'react'
import { Activity, AlertTriangle, ArrowLeft, ArrowRight, ChevronLeft, ChevronRight, CircuitBoard, Inbox, LoaderCircle, X } from 'lucide-react'
import { Link } from 'react-router-dom'
import { label, type Page } from './api'

export function Brand() {
  return <div className="brand"><div className="brand-icon"><CircuitBoard size={23} strokeWidth={2.2} /></div>
    <div><strong>ForgeWatch</strong><small>Industrial Operations</small></div></div>
}

export function PageTitle({ title, description, children }: { title: string; description?: string; children?: ReactNode }) {
  return <div className="page-title"><div><h1>{title}</h1>{description && <p>{description}</p>}</div>
    {children && <div className="page-actions">{children}</div>}</div>
}

export function Panel({ title, subtitle, action, children, className = '' }: {
  title: string; subtitle?: string; action?: ReactNode; children: ReactNode; className?: string
}) {
  return <section className={'panel ' + className}><header className="panel-header"><div><h2>{title}</h2>
    {subtitle && <p>{subtitle}</p>}</div>{action}</header>{children}</section>
}

export function Status({ value }: { value: string }) {
  return <span className={'status status-' + value.toLowerCase()}><i />{label(value === 'MAINTENANCE' ? 'UNDER_MAINTENANCE' : value)}</span>
}

export function State({ pending, error, empty, retry }: {
  pending?: boolean; error?: Error | null; empty?: string; retry?: () => void
}) {
  if (error) return <div className="state error" role="alert"><AlertTriangle size={20} /><span>{error.message}</span>
    {retry && <button className="button button-sm" onClick={retry}>Retry</button>}</div>
  if (pending) return <div className="state" role="status"><LoaderCircle className="spin" size={20} />Loading…</div>
  return empty ? <div className="state"><Inbox size={22} />{empty}</div> : null
}

export function Pager({ result, onPage }: { result: Page<unknown>; onPage: (page: number) => void }) {
  return <div className="pager"><span>{result.total ? result.page * result.size + 1 : 0}–
    {Math.min((result.page + 1) * result.size, result.total)} of {result.total}</span>
    <div><button className="icon-button" aria-label="Previous page" disabled={result.page === 0}
      onClick={() => onPage(result.page - 1)}><ChevronLeft size={17} /></button>
    <button className="icon-button" aria-label="Next page" disabled={(result.page + 1) * result.size >= result.total}
      onClick={() => onPage(result.page + 1)}><ChevronRight size={17} /></button></div></div>
}

export function TextLink({ to, children }: { to: string; children: ReactNode }) {
  return <Link className="text-link" to={to}>{children}<ArrowRight size={14} /></Link>
}

export function BackLink({ to, children }: { to: string; children: ReactNode }) {
  return <Link className="back-link" to={to}><ArrowLeft size={15} />{children}</Link>
}

export function Live({ connecting = false }: { connecting?: boolean }) {
  return <span className={'live ' + (connecting ? 'live-paused' : '')}>
    <Activity size={15} />{connecting ? 'Reconnecting' : 'Live updates'}
  </span>
}

export function Drawer({ title, close, children }: { title: string; close: () => void; children: ReactNode }) {
  const dialog = useRef<HTMLDialogElement>(null)
  useEffect(() => {
    const element = dialog.current
    element?.showModal()
    return () => { element?.close() }
  }, [])
  return <dialog className="drawer" ref={dialog} aria-label={title} onCancel={event => {
    event.preventDefault()
    close()
  }} onClick={event => {
    if (event.target === event.currentTarget && (event.clientX < event.currentTarget.getBoundingClientRect().left)) close()
  }}>
    <div className="drawer-head"><h2>{title}</h2>
      <button className="icon-button" aria-label="Close" onClick={close}><X size={20} /></button></div>
    {children}
  </dialog>
}
