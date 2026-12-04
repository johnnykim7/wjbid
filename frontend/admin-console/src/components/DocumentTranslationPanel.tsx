import { useCallback, useEffect, useRef, useState } from 'react'
import { EditorContent, useEditor } from '@tiptap/react'
import { Languages } from 'lucide-react'
import { Alert, AlertDescription, Button, Spinner } from '@therecommerce-develop/ds-ui'
import { getDocumentTranslation, startDocumentTranslation } from '../api/client'
import { documentContentExtensions } from './documentEditorExtensions'
import { describeTranslation, TRANSLATION_TEXT } from './documentTranslation'
import type { DocumentTranslationView } from './documentTranslation'

// 다른 진행 표시(입찰 분석, 고객 서류 읽기)와 같은 주기
const POLL_INTERVAL_MS = 10_000

/**
 * CR-215 「한글」 탭. 보고 있는 판의 관리자 검토용 한글 번역 문서 전체를 읽기 전용으로 보인다(BID-EDIT-004).
 * 이 칸이 떠 있는 동안만 번역 중 상태를 다시 읽는다. 「영문」 탭으로 바꾸거나 화면을 떠나면 칸이 내려가 멈춘다.
 */
export default function DocumentTranslationPanel({ documentId, versionNo }: {
  documentId: string
  versionNo: number | null
}) {
  const [view, setView] = useState<DocumentTranslationView | null>(null)
  const [loadFailed, setLoadFailed] = useState(false)
  const [message, setMessage] = useState('')
  const [busy, setBusy] = useState(false)

  const viewer = useEditor({
    extensions: documentContentExtensions(),
    editable: false,
    editorProps: { attributes: { class: 'prose prose-sm max-w-none p-4' } },
  })

  const load = useCallback(async () => {
    if (!versionNo) return
    try {
      const res = await getDocumentTranslation(documentId, versionNo)
      setView(res.data)
      setLoadFailed(false)
    } catch {
      setLoadFailed(true)
    }
  }, [documentId, versionNo])

  useEffect(() => {
    setView(null)
    setMessage('')
    load()
  }, [load])

  const running = view?.current?.status === 'RUNNING'
  useEffect(() => {
    if (!running) return
    const timer = window.setInterval(load, POLL_INTERVAL_MS)
    return () => window.clearInterval(timer)
  }, [running, load])

  const shown = view ? describeTranslation(view) : null

  // 번역 중에는 10초마다 같은 앞 판 본문이 다시 오므로 내용이 바뀔 때만 갈아 끼워 읽던 자리를 지킨다
  const contentKey = shown?.content ? JSON.stringify(shown.content) : ''
  const shownKey = useRef('')
  useEffect(() => {
    if (!viewer || !contentKey || shownKey.current === contentKey) return
    viewer.commands.setContent(JSON.parse(contentKey))
    shownKey.current = contentKey
  }, [viewer, contentKey])

  const start = async () => {
    if (!versionNo || busy) return
    setBusy(true)
    setMessage('')
    try {
      await startDocumentTranslation(documentId, versionNo)
    } catch (err) {
      const res = (err as { response?: { status?: number; data?: { error?: string } } })?.response
      // 이미 번역 끝인 판이면 다시 읽어 그 번역을 보인다
      if (!(res?.status === 409 && res.data?.error === 'TRANSLATION_ALREADY_DONE')) {
        setMessage(res?.status === 409 && res.data?.error === 'NOTHING_TO_TRANSLATE'
          ? TRANSLATION_TEXT.nothingToTranslate
          : TRANSLATION_TEXT.startFailed)
      }
    } finally {
      setBusy(false)
      await load()
    }
  }

  return (
    <div className="flex min-h-0 flex-1 flex-col">
      <div className="space-y-2 border-b border-border px-4 py-3">
        <div className="flex flex-wrap items-center gap-x-3 gap-y-2">
          <span className="text-sm font-medium text-foreground">{TRANSLATION_TEXT.head(versionNo ?? 0)}</span>
          <span className="text-xs text-muted-foreground">{TRANSLATION_TEXT.guide}</span>
          {shown?.action && (
            <Button size="sm" variant="primary" className="ml-auto" onClick={start} disabled={busy}>
              {busy ? <Spinner /> : <Languages />}
              {shown.action === 'start' ? TRANSLATION_TEXT.start : TRANSLATION_TEXT.retry}
            </Button>
          )}
        </div>
        {shown?.notes.map((note) => (
          <Alert key={note.text} variant={note.tone} appearance="light" size="sm">
            <AlertDescription>{note.text}</AlertDescription>
          </Alert>
        ))}
        {(message || loadFailed) && (
          <Alert variant="destructive" appearance="light" size="sm">
            <AlertDescription>{message || TRANSLATION_TEXT.loadFailed}</AlertDescription>
          </Alert>
        )}
      </div>
      <div className="min-h-0 flex-1 overflow-auto">
        {shown?.content ? (
          <EditorContent editor={viewer} />
        ) : (
          shown?.placeholder && <p className="p-4 text-sm text-muted-foreground">{shown.placeholder}</p>
        )}
      </div>
    </div>
  )
}
