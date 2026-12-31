import '@testing-library/jest-dom/vitest'
import { fireEvent, render, screen } from '@testing-library/react'
import { beforeAll, expect, test, vi } from 'vitest'
import { EquipmentForm } from './Equipment'
import { scheduleError } from './Maintenance'

beforeAll(() => {
  HTMLDialogElement.prototype.showModal = function () { this.setAttribute('open', '') }
  HTMLDialogElement.prototype.close = function () { this.removeAttribute('open') }
})

test('equipment registration requires an identifier and core asset metadata', () => {
  render(<EquipmentForm close={vi.fn()} />)
  const id = screen.getByRole('textbox', { name: 'Machine identifier' })
  expect(id).toBeRequired()
  expect(screen.getByRole('textbox', { name: 'Equipment name' })).toBeRequired()
  expect(screen.getByRole('textbox', { name: 'Production line' })).toBeRequired()
  fireEvent.change(id, { target: { value: 'bad machine' } })
  expect(id).toBeInvalid()
  fireEvent.change(id, { target: { value: 'CNC-901' } })
  expect(id).toBeValid()
})

test('rejects a deadline earlier than the scheduled time', () => {
  expect(scheduleError('2026-04-04T12:00', '2026-04-04T11:00')).toMatch(/Deadline/)
  expect(scheduleError('2026-04-04T12:00', '2026-04-04T12:01')).toBe('')
})
