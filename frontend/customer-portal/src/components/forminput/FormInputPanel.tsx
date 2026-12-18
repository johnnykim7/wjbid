import { useCallback, useEffect, useRef, useState } from 'react'
import {
  Checkbox,
  Collapsible,
  CollapsibleContent,
  CollapsibleTrigger,
  Label,
  RadioGroup,
  RadioGroupItem,
} from '@therecommerce-develop/ds-ui'
import { Button } from '../ui/button'
import { Input } from '../ui/input'
import { LoadingSpinner } from '../ui/loading-spinner'
import { cn } from '../../lib/utils'
import { getFormInputs, saveFormInputs } from '../../api/client'
import { FORM_INPUT_TEXT as T } from '../../data/formInputContent'
import type { FormInputAnswer, FormInputField, FormInputs } from '../../types/formInput'

/** 서버(FormText.HANGUL)와 같은 범위 */
const HANGUL = /[\u1100-\u11FF\u3130-\u318F\uAC00-\uD7A3]/

interface Draft {
  leftBlank: boolean
  choice: number | null
  values: string[]
}

interface Notice {
  kind: 'ok' | 'error'
  text: string
  retry?: boolean
}

/** 서버가 저장 전에 하는 것과 같게 앞뒤 공백을 떼고 이어진 공백을 하나로 본다 */
function clean(value: string): string {
  return value.trim().replace(/\s+/g, ' ')
}

function savedOf(field: FormInputField): Draft {
  const answer = field.answer
  const values = answer?.values ? [...answer.values] : []
  while (values.length < Math.max(1, field.slots.length)) values.push('')
  return { leftBlank: !!answer?.leftBlank, choice: answer?.choice ?? null, values }
}

function sameAsSaved(field: FormInputField, draft: Draft): boolean {
  const saved = savedOf(field)
  if (draft.leftBlank !== saved.leftBlank) return false
  if (draft.leftBlank) return true
  if (field.type === 'CHOICE') return draft.choice === saved.choice
  return draft.values.map(clean).join('\n') === saved.values.map(clean).join('\n')
}

function problemOf(value: string, maxLength: number): string | null {
  if (HANGUL.test(value)) return T.hangul
  if (clean(value).length > maxLength) return T.tooLong(maxLength)
  return null
}

function answerOf(field: FormInputField, draft: Draft): FormInputAnswer {
  const choice = field.type === 'CHOICE'
  return {
    key: field.key,
    leftBlank: draft.leftBlank,
    choice: draft.leftBlank || !choice ? null : draft.choice,
    values: draft.leftBlank || choice ? null : draft.values,
  }
}

function errorOf(error: unknown): { code?: string; message?: string } {
  const data = (error as { response?: { data?: { error?: string; message?: string } } }).response?.data
  return { code: data?.error, message: data?.message }
}

const WRAP = 'p-6 max-w-5xl mx-auto max-md:px-0 max-md:py-3.5'

/**
 * 고객 입찰 상세의 정부 양식 탭 (CR-229, T3-3 「정부 양식 영역」).
 * 저장하지 않은 값은 이 부품 안에만 있으므로 다른 탭으로 옮겨도 부품을 내리지 않는다
 */
export function FormInputPanel({ bidRequestId, onSaved }: { bidRequestId: string; onSaved: () => void }) {
  const [data, setData] = useState<FormInputs | null>(null)
  const [loadError, setLoadError] = useState(false)
  const [drafts, setDrafts] = useState<Record<string, Draft>>({})
  const [closed, setClosed] = useState<Set<string>>(() => new Set())
  const [notice, setNotice] = useState<Notice | null>(null)
  const [saving, setSaving] = useState(false)
  const top = useRef<HTMLDivElement>(null)

  const load = useCallback(async () => {
    setLoadError(false)
    try {
      const res = await getFormInputs(bidRequestId)
      setData(res.data)
    } catch {
      setLoadError(true)
    }
  }, [bidRequestId])

  useEffect(() => {
    void load()
  }, [load])

  const reload = async () => {
    setDrafts({})
    setNotice(null)
    await load()
  }

  if (!data) {
    if (loadError) {
      return (
        <div className={WRAP}>
          <div className="flex flex-wrap items-center justify-between gap-3 rounded-xl border border-danger/30 bg-danger-soft p-4 text-sm text-danger">
            <span>{T.loadError}</span>
            <Button variant="outline" size="sm" onClick={reload}>
              {T.retry}
            </Button>
          </div>
        </div>
      )
    }
    return (
      <div className="flex justify-center py-12">
        <LoadingSpinner />
      </div>
    )
  }
  if (data.status === 'NOT_READY' || data.status === 'NOT_APPLICABLE') {
    return (
      <p className="text-sm text-ink-mute text-center py-12">
        {data.status === 'NOT_READY' ? T.notReady : T.notApplicable}
      </p>
    )
  }

  const current = (field: FormInputField) => drafts[field.key] ?? savedOf(field)
  const answerable = data.forms.flatMap((form) => form.fields).filter((field) => field.type !== 'SIGNATURE')
  const changed = answerable.filter((field) => drafts[field.key] && !sameAsSaved(field, drafts[field.key]))
  const blocked = answerable.some((field) => {
    const draft = current(field)
    return !draft.leftBlank && field.type !== 'CHOICE' && draft.values.some((v) => problemOf(v, data.maxLength))
  })

  const update = (field: FormInputField, patch: Partial<Draft>) => {
    setDrafts((prev) => ({ ...prev, [field.key]: { ...(prev[field.key] ?? savedOf(field)), ...patch } }))
    setNotice(null)
  }

  const toggle = (sectionId: string, open: boolean) =>
    setClosed((prev) => {
      const next = new Set(prev)
      if (open) next.delete(sectionId)
      else next.add(sectionId)
      return next
    })

  const save = async () => {
    setSaving(true)
    setNotice(null)
    try {
      const res = await saveFormInputs(bidRequestId, changed.map((field) => answerOf(field, current(field))))
      setData(res.data)
      setDrafts({})
      setNotice({ kind: 'ok', text: T.saved })
      onSaved()
    } catch (e) {
      const { code, message } = errorOf(e)
      if (code === 'FORM_INPUT_LOCKED') {
        setDrafts({})
        await load()
        setNotice({ kind: 'error', text: message ?? T.locked })
      } else if (code === 'FORM_INPUT_INVALID') {
        setNotice({ kind: 'error', text: message ?? T.invalid, retry: true })
      } else if (code === 'FORM_INPUT_SECTION_BUSY') {
        setNotice({ kind: 'error', text: message ?? T.sectionBusy })
      } else {
        setNotice({ kind: 'error', text: code?.startsWith('FORM_INPUT_') && message ? message : T.saveError })
      }
    } finally {
      setSaving(false)
      top.current?.scrollIntoView({ block: 'start' })
    }
  }

  return (
    <div ref={top} className={cn(WRAP, 'space-y-4 scroll-mt-4')}>
      <div className="rounded-xl border border-line bg-white p-4">
        <p className="text-sm leading-relaxed text-ink">{T.guide}</p>
        <p className="mt-1 text-sm font-semibold text-ink">
          {data.status === 'COMPLETE' ? T.complete : T.progress(data.totalCount, data.answeredCount)}
        </p>
      </div>

      {notice && (
        <div
          role={notice.kind === 'error' ? 'alert' : 'status'}
          className={cn(
            'flex flex-wrap items-center justify-between gap-3 rounded-xl border p-4 text-sm',
            notice.kind === 'ok' ? 'border-success/30 bg-success-soft text-success' : 'border-danger/30 bg-danger-soft text-danger',
          )}
        >
          <span>{notice.text}</span>
          {notice.retry && (
            <Button variant="outline" size="sm" onClick={reload}>
              {T.retry}
            </Button>
          )}
        </div>
      )}

      {data.forms.map((form) => {
        const open = !closed.has(form.sectionId)
        const done = form.totalCount > 0 && form.answeredCount === form.totalCount
        const locked = !data.editable || form.busy
        return (
          <Collapsible
            key={form.sectionId}
            open={open}
            onOpenChange={(next) => toggle(form.sectionId, next)}
            className="rounded-xl border border-line bg-white"
          >
            <CollapsibleTrigger className="flex w-full items-center gap-3 px-4 py-3.5 text-left">
              <span className="min-w-0 flex-1">
                <span className="block text-sm font-semibold text-ink [overflow-wrap:anywhere]">{form.title}</span>
                {form.sourceFile && (
                  <span className="mt-0.5 block text-xs text-ink-mute [overflow-wrap:anywhere]">
                    {T.source(form.sourceFile, form.pageFrom, form.pageTo)}
                  </span>
                )}
              </span>
              <span
                className={cn(
                  'flex-none rounded-full px-2.5 py-0.5 text-xs font-semibold',
                  done ? 'bg-success-soft text-success' : 'bg-surface text-ink-mute',
                )}
              >
                {form.answeredCount} / {form.totalCount}
              </span>
              <i className={`fa-solid fa-chevron-${open ? 'up' : 'down'} flex-none text-ink-mute`} aria-hidden />
            </CollapsibleTrigger>
            <CollapsibleContent>
              {form.busy && (
                <p className="border-t border-line-soft bg-warning-soft px-4 py-2.5 text-sm text-warning">{T.busy}</p>
              )}
              {form.fields.map((field) => (
                <FieldItem
                  key={field.key}
                  field={field}
                  draft={current(field)}
                  maxLength={data.maxLength}
                  locked={locked}
                  onChange={(patch) => update(field, patch)}
                />
              ))}
            </CollapsibleContent>
          </Collapsible>
        )
      })}

      {data.editable && (
        <div className="sticky bottom-0 z-[5] flex items-center justify-between gap-3 rounded-xl border border-line bg-white px-4 py-3 shadow-[0_-2px_10px_rgba(0,0,0,0.05)]">
          <span className="text-sm text-ink">{changed.length ? T.changed(changed.length) : T.noChange}</span>
          <Button disabled={!changed.length || blocked || saving} onClick={save}>
            {saving ? T.saving : T.save}
          </Button>
        </div>
      )}
    </div>
  )
}

function FieldItem({
  field,
  draft,
  maxLength,
  locked,
  onChange,
}: {
  field: FormInputField
  draft: Draft
  maxLength: number
  locked: boolean
  onChange: (patch: Partial<Draft>) => void
}) {
  const name = field.label || field.anchor.replace(/\s+/g, ' ')
  const id = `fi-${field.key}`
  const title = (
    <p className="text-sm font-semibold leading-normal text-ink [overflow-wrap:anywhere]">
      {name}
      <span className="ml-1.5 whitespace-nowrap text-xs font-normal text-ink-mute">{T.page(field.page)}</span>
    </p>
  )

  if (field.type === 'SIGNATURE') {
    return (
      <div className="border-t border-line-soft p-4">
        {title}
        <p className="mt-1 text-sm text-ink-mute">{T.signature}</p>
      </div>
    )
  }

  const off = locked || draft.leftBlank
  const many = draft.values.length > 1
  const problem =
    field.type === 'CHOICE' || draft.leftBlank ? null : draft.values.map((v) => problemOf(v, maxLength)).find(Boolean)

  return (
    <div className="border-t border-line-soft p-4">
      <div className="flex items-start justify-between gap-3 max-md:flex-wrap">
        {title}
        <div className="flex flex-none items-center gap-1.5">
          <Checkbox
            id={`${id}-blank`}
            checked={draft.leftBlank}
            disabled={locked}
            onCheckedChange={(checked) => onChange({ leftBlank: checked === true })}
          />
          <Label htmlFor={`${id}-blank`} className="whitespace-nowrap text-sm font-normal text-ink-sub">
            {T.leftBlank}
          </Label>
        </div>
      </div>

      <Excerpt field={field} draft={draft} />

      {field.type === 'CHOICE' ? (
        <RadioGroup
          className="mt-3 flex flex-col gap-2"
          value={!draft.leftBlank && draft.choice != null ? String(draft.choice) : ''}
          disabled={off}
          onValueChange={(value) => onChange({ choice: Number(value) })}
        >
          {field.options.map((option, i) => {
            const on = !draft.leftBlank && draft.choice === i
            return (
              <Label
                key={i}
                htmlFor={`${id}-o${i}`}
                className={cn(
                  'flex items-start gap-2.5 rounded-lg border px-3 py-2.5 text-sm font-normal leading-normal',
                  on ? 'border-brand bg-brand-softer' : 'border-line',
                  off ? 'cursor-default opacity-55' : 'cursor-pointer',
                )}
              >
                <RadioGroupItem
                  id={`${id}-o${i}`}
                  value={String(i)}
                  className="mt-0.5 flex-none"
                  // 고른 보기를 다시 누르면 선택을 푼다. 값이 같으면 onValueChange 가 오지 않아 여기서 받는다
                  onClick={() => on && onChange({ choice: null })}
                />
                <span className="[overflow-wrap:anywhere]">{option}</span>
              </Label>
            )
          })}
        </RadioGroup>
      ) : (
        <>
          <div className={cn('mt-3 grid gap-2.5', many ? 'grid-cols-3 max-md:grid-cols-1' : 'grid-cols-1')}>
            {draft.values.map((value, i) => {
              const wrong = !draft.leftBlank && !!problemOf(value, maxLength)
              return (
                <div key={i} className="flex min-w-0 items-center gap-2">
                  {many && (
                    <span className="flex h-6 min-w-6 flex-none items-center justify-center rounded bg-brand-soft px-1 text-xs font-bold text-brand">
                      {i + 1}
                    </span>
                  )}
                  <Input
                    aria-label={many ? `${name} ${i + 1}` : name}
                    aria-invalid={wrong || undefined}
                    className={cn('min-w-0', wrong && 'border-danger')}
                    disabled={off}
                    value={value}
                    onChange={(e) => {
                      const values = [...draft.values]
                      values[i] = e.target.value
                      onChange({ values })
                    }}
                  />
                </div>
              )
            })}
          </div>
          {problem && <p className="mt-1.5 text-xs text-danger">{problem}</p>}
        </>
      )}
    </div>
  )
}

/** 양식 원문 구절. 값이 들어갈 자리에 지금 적은 값(선택은 X)을 넣어 보인다 */
function Excerpt({ field, draft }: { field: FormInputField; draft: Draft }) {
  return (
    <div className="mt-2.5 whitespace-pre-wrap rounded-lg bg-surface px-3 py-2.5 text-xs leading-relaxed text-ink-sub [overflow-wrap:anywhere]">
      {field.excerpt.map((part, i) => {
        if (part.slot == null) return <span key={i}>{part.text}</span>
        const slot = part.slot
        let text: string
        let filled: boolean
        if (field.type === 'CHOICE') {
          filled = !draft.leftBlank && draft.choice === slot
          text = filled ? 'X' : '\u00a0'
        } else {
          const value = clean(draft.values[slot] ?? '')
          filled = !draft.leftBlank && value !== ''
          text = filled ? value : field.slots.length > 1 ? String(slot + 1) : '\u00a0'
        }
        return (
          <span
            key={i}
            className={cn(
              'mx-0.5 inline-flex min-w-6 items-center justify-center rounded px-1.5 font-bold',
              filled ? 'bg-brand text-white' : 'bg-brand-soft text-brand',
              !filled && field.slots.length <= 1 && field.type !== 'CHOICE' && 'min-w-12',
            )}
          >
            {text}
          </span>
        )
      })}
    </div>
  )
}
