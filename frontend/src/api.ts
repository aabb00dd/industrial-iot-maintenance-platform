import Keycloak from 'keycloak-js'
import { QueryClient, useQuery } from '@tanstack/react-query'

export const identity = new Keycloak({
  url: new URL('/auth', window.location.origin).href,
  realm: 'forgewatch',
  clientId: 'forgewatch-web',
})

export const queryClient = new QueryClient({
  defaultOptions: { queries: {
    staleTime: 3000,
    retry: (count, error) => (!(error instanceof ApiError) || error.status >= 500) && count < 2,
    refetchOnReconnect: 'always',
  } },
})

export class ApiError extends Error {
  constructor(public status: number, message: string, public fields?: Record<string, string>) {
    super(message)
  }
}

export async function api<T>(path: string, options: RequestInit = {}): Promise<T> {
  const headers = new Headers(options.headers)
  if (identity.authenticated) {
    await identity.updateToken(25)
    headers.set('Authorization', 'Bearer ' + identity.token)
  }
  if (options.body) headers.set('Content-Type', 'application/json')
  const response = await fetch('/api' + path, { ...options, headers, cache: 'no-store' })
  if (!response.ok) {
    const problem = await response.json().catch(() => null)
    throw new ApiError(response.status, problem?.detail || 'Request failed (' + response.status + ')', problem?.fields)
  }
  return response.json()
}

export function useApi<T>(path: string, interval = 0, enabled = true) {
  return useQuery({
    queryKey: [path], enabled, queryFn: ({ signal }) => api<T>(path, { signal }),
    refetchInterval: interval || false,
  })
}

export function params(values: Record<string, string | number | undefined>) {
  const query = new URLSearchParams()
  for (const [key, value] of Object.entries(values)) {
    if (value !== '' && value !== undefined) query.set(key, String(value))
  }
  return query.size ? '?' + query.toString() : ''
}

export interface Page<T> { items: T[]; page: number; size: number; total: number }
export interface User { username: string; roles: string[] }
export type MachineType = 'CNC' | 'PRESS' | 'PUMP' | 'CONVEYOR' | 'ROBOT'
export type MachineStatus = 'OPERATIONAL' | 'WARNING' | 'CRITICAL' | 'MAINTENANCE' | 'OFFLINE'
export interface Metadata {
  id: string; name: string; machineType: MachineType; productionLine: string; location: string;
  installedOn: string; serviceMode: boolean; revision?: number
}
export interface Sample {
  timestamp: string; temperature: number; vibration: number; utilisation: number;
  operatingHours: number; rpm: number | null; synthetic: boolean
}
export interface Machine {
  metadata: Metadata; status: MachineStatus; lastEventAt: string | null;
  temperature: number | null; vibration: number | null; utilisation: number | null;
  operatingHours: number | null; rpm: number | null; synthetic: boolean | null
}
export interface Alert {
  id: string; equipmentId: string; equipmentName: string; rule: string; severity: 'WARNING' | 'CRITICAL';
  detail: string; openedAt: string; acknowledgedAt: string | null; acknowledgedBy: string | null;
  resolvedAt: string | null; resolvedBy: string | null; clearedAt: string | null
}
export interface Audit { action: string; actor: string; occurredAt: string; note?: string }
export interface Overview {
  equipment: { total: number; operational: number; warning: number; critical: number; maintenance: number; offline: number };
  activeAlerts: number; criticalAlerts: number; openOrders: number; overdueOrders: number; recentAlerts: Alert[]
}
export type Priority = 'LOW' | 'NORMAL' | 'HIGH' | 'URGENT'
export type OrderStatus = 'OPEN' | 'SCHEDULED' | 'IN_PROGRESS' | 'COMPLETED' | 'CANCELLED'
export interface Order {
  id: string; equipmentId: string; equipmentName: string; alertId: string | null;
  title: string; description: string; priority: Priority; status: OrderStatus; technician: string | null; supportTechnician: string | null;
  scheduledFor: string | null; dueAt: string | null; createdAt: string; updatedAt: string; version: number
}
export interface Technician { username: string; firstName: string; lastName: string }
export interface Rules {
  machineType: MachineType; tempWarning: number; tempCritical: number; vibrationWarning: number;
  vibrationCritical: number; minUtilisation: number; staleSeconds: number
}
export const label = (value: string) => value.toLowerCase().replaceAll('_', ' ').replace(/^./, c => c.toUpperCase())
export const date = (value: string | null | undefined) => value ? new Date(value).toLocaleString('en-GB', {
  day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit',
}) : '—'
export const readout = (value: number | null | undefined, unit: string, decimals = 1) =>
  value == null ? '—' : value.toFixed(decimals) + ' ' + unit
