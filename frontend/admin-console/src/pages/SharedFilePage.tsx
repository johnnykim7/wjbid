/**
 * CR-196: 자료실 (T3-3 「자료실」, T3-4 「CR-196: 자료실」).
 * CR-198: 서버는 비밀번호를 남기지 않아 올리기 응답에 한 번만 온다. 안내를 닫으면 화면에서도 지운다.
 * CR-199: 비밀자료만 비밀번호를 건다. 일반자료가 초기값이고, 비밀자료를 잇달아 올리다 실수하지 않게 올린 뒤에도 고른 구분을 그대로 둔다.
 * CR-206: 1GB 까지 올리도록 나눠 보내고, 받기는 화면 메모리를 거치지 않게 브라우저 내려받기로 연다.
 */
import { useCallback, useEffect, useRef, useState } from 'react'
import { Check, Copy, Download, Info, Search, Trash2, Upload } from 'lucide-react'
import {
  Alert,
  AlertDescription,
  Button,
  Card,
  CardFooter,
  CardHeader,
  CardTable,
  ConfirmDialog,
  Dialog,
  DialogBody,
  DialogContent,
  DialogFooter,
  DialogHeader,
  DialogTitle,
  Input,
  InputWrapper,
  Label,
  RadioGroup,
  RadioGroupItem,
  Spinner,
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
  Tabs,
  TabsContent,
  TabsList,
  TabsTrigger,
} from '@therecommerce-develop/ds-ui'
import {
  deleteSharedFile,
  getSharedFileLogs,
  getSharedFiles,
  issueSharedFileDownloadTicket,
  sharedFileDownloadUrl,
  uploadSharedFile,
  type SharedFileItem,
  type SharedFileList,
  type SharedFileLogPage,
  type SharedFileRules,
  type SharedFileUploaded,
} from '../api/client'
import ListPagination from '../components/ListPagination'
import { TableMessageRow } from '../components/LoadState'
import { ToneBadge } from '../components/StateBadge'
import { downloadFromUrl, sizeText } from '../utils/files'

const T = {
  intro: '비밀자료로 올리면 비밀번호가 화면에 한 번 보이고 내 메일로도 옵니다. 함께 볼 관리자에게 그 비밀번호를 알려 주세요. 일반자료는 비밀번호 없이 받습니다',
  general: '일반자료',
  secret: '비밀자료',
  upload: '파일 올리기',
  uploading: (percent: number) => `보내는 중 ${percent}%`,
  finishing: '저장 중',
  rules: (r: SharedFileRules) =>
    `한 파일 ${r.maxUploadMb}MB 까지. 받지 않는 파일 종류: ${r.blockedExtensions.join(', ')}`,
  tabFiles: '파일',
  tabLogs: '기록',
  fileCols: ['파일 이름', '크기', '올린 사람', '등록일', ''],
  logCols: ['때', '관리자', '파일 이름', '구분', 'IP'],
  empty: '올라온 파일이 없습니다',
  logsEmpty: '기록이 없습니다',
  search: '검색',
  fileSearch: '파일 이름이나 올린 사람을 입력하세요',
  logSearch: '파일 이름이나 관리자를 입력하세요',
  notFound: '찾는 파일이 없습니다',
  logsNotFound: '찾는 기록이 없습니다',
  locked: '잠김',
  receive: '받기',
  remove: '삭제',
  close: '닫기',
  loadFail: '불러오지 못했습니다.',
  retry: '다시 시도',
  uploadFail: '올리지 못했습니다.',
  uploadedTitle: (name: string) => `${name} 파일 비밀번호`,
  uploaded: (mailedTo: string) => `${mailedTo}로도 보냈습니다. 이 안내를 닫으면 비밀번호를 다시 볼 수 없습니다`,
  uploadedGeneral: (name: string) => `${name} 파일을 일반자료로 올렸습니다`,
  copy: '복사',
  copied: '복사했습니다',
  copyFail: '복사하지 못했습니다. 비밀번호를 직접 적어 두세요',
  blocked: (name: string) => `${name}: 이 종류의 파일은 올릴 수 없습니다`,
  tooLarge: (name: string, mb: number) => `${name}: 한 파일 ${mb}MB 를 넘어 올릴 수 없습니다`,
  receiveTitle: '내려받기',
  password: '파일 비밀번호',
  receiving: '받는 중',
  wrong: (n: number) => `비밀번호가 맞지 않습니다. ${n}번 남았습니다`,
  lockedFor: (n: number) => `많이 틀려 잠겼습니다. ${n}분 뒤 다시 시도해 주세요`,
  receiveFail: '받지 못했습니다.',
  confirmTitle: '파일을 삭제할까요?',
  confirm: (name: string) => `${name} 을 삭제합니다. 되돌릴 수 없습니다.`,
  deleteFail: '삭제하지 못했습니다.',
}

const ACTION_LABEL: Record<string, string> = {
  UPLOAD: '올리기',
  DOWNLOAD: '받기',
  WRONG_PASSWORD: '비밀번호가 맞지 않습니다',
  LOCKED: '잠김',
  DELETE: '삭제',
}

interface DownloadErrorBody {
  remainingAttempts?: number
  retryAfterMinutes?: number
  message?: string
}

const serverMessage = (e: unknown): string | undefined =>
  (e as { response?: { data?: { message?: string } } })?.response?.data?.message

const downloadFailure = (e: unknown): { status?: number; body: DownloadErrorBody } => {
  const response = (e as { response?: { status?: number; data?: DownloadErrorBody } } | null)?.response
  return { status: response?.status, body: response?.data ?? {} }
}

const timeText = (value: string) => value.slice(0, 16).replace('T', ' ')

const extensionOf = (name: string) => {
  const trimmed = name.replace(/[. ]+$/, '')
  const dot = trimmed.lastIndexOf('.')
  return dot < 0 ? '' : trimmed.slice(dot + 1).toLowerCase()
}

export default function SharedFilePage() {
  const [tab, setTab] = useState('files')
  const [list, setList] = useState<SharedFileList | null>(null)
  const [page, setPage] = useState(0)
  const [failed, setFailed] = useState(false)
  const [uploadStatus, setUploadStatus] = useState<string | null>(null)
  const uploading = uploadStatus !== null
  const [secret, setSecret] = useState(false)
  const [actionError, setActionError] = useState<string | null>(null)
  const [uploaded, setUploaded] = useState<SharedFileUploaded | null>(null)
  const [copyState, setCopyState] = useState<'idle' | 'copied' | 'failed'>('idle')
  const [keywordInput, setKeywordInput] = useState('')
  const [keyword, setKeyword] = useState('')
  const [logKeywordInput, setLogKeywordInput] = useState('')
  const [logKeyword, setLogKeyword] = useState('')
  const [receivingFile, setReceivingFile] = useState<SharedFileItem | null>(null)
  const [receivingGeneralId, setReceivingGeneralId] = useState<string | null>(null)
  const [password, setPassword] = useState('')
  const [receiving, setReceiving] = useState(false)
  const [receiveError, setReceiveError] = useState<string | null>(null)
  const [locked, setLocked] = useState(false)
  const [removing, setRemoving] = useState<SharedFileItem | null>(null)
  const [logs, setLogs] = useState<SharedFileLogPage | null>(null)
  const [logPage, setLogPage] = useState(0)
  const fileInput = useRef<HTMLInputElement>(null)

  const loadFiles = useCallback(() => {
    getSharedFiles(page, keyword)
      .then(({ data }) => {
        setList(data)
        setFailed(false)
      })
      .catch(() => setFailed(true))
  }, [page, keyword])

  useEffect(() => {
    loadFiles()
  }, [loadFiles])

  useEffect(() => {
    if (tab !== 'logs') return
    getSharedFileLogs(logPage, logKeyword)
      .then(({ data }) => {
        setLogs(data)
        setFailed(false)
      })
      .catch(() => setFailed(true))
  }, [tab, logPage, logKeyword])

  const applyKeyword = () => {
    setKeyword(keywordInput.trim())
    setPage(0)
  }

  const applyLogKeyword = () => {
    setLogKeyword(logKeywordInput.trim())
    setLogPage(0)
  }

  const closeUploaded = () => {
    setUploaded(null)
    setCopyState('idle')
  }

  const copyPassword = async () => {
    if (!uploaded?.password) return
    try {
      await navigator.clipboard.writeText(uploaded.password)
      setCopyState('copied')
    } catch {
      setCopyState('failed')
    }
  }

  const onPick = async (e: React.ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0]
    e.target.value = ''
    if (!file || !list) return
    setActionError(null)
    closeUploaded()
    if (list.rules.blockedExtensions.includes(extensionOf(file.name))) {
      setActionError(T.blocked(file.name))
      return
    }
    if (file.size > list.rules.maxUploadMb * 1024 * 1024) {
      setActionError(T.tooLarge(file.name, list.rules.maxUploadMb))
      return
    }
    setUploadStatus(T.uploading(0))
    try {
      const { data } = await uploadSharedFile(file, secret, {
        onSent: (sent) => setUploadStatus(T.uploading(Math.min(99, Math.floor((sent / file.size) * 100)))),
        onFinishing: () => setUploadStatus(T.finishing),
      })
      setUploaded(data)
      if (page === 0) loadFiles()
      else setPage(0)
    } catch (err) {
      setActionError(serverMessage(err) ?? T.uploadFail)
    } finally {
      setUploadStatus(null)
    }
  }

  const receiveGeneral = async (file: SharedFileItem) => {
    setActionError(null)
    setReceivingGeneralId(file.id)
    try {
      const { data } = await issueSharedFileDownloadTicket(file.id)
      downloadFromUrl(sharedFileDownloadUrl(data.ticket), file.fileName)
    } catch (err) {
      setActionError(downloadFailure(err).body.message ?? T.receiveFail)
    } finally {
      setReceivingGeneralId(null)
    }
  }

  const openReceive = (file: SharedFileItem) => {
    if (!file.secret) {
      receiveGeneral(file)
      return
    }
    setPassword('')
    setReceiveError(null)
    setLocked(false)
    setReceivingFile(file)
  }

  const closeReceive = () => {
    setPassword('')
    setReceiveError(null)
    setLocked(false)
    setReceivingFile(null)
  }

  const receive = async (e: React.FormEvent) => {
    e.preventDefault()
    if (!receivingFile || !password || locked) return
    setReceiving(true)
    setReceiveError(null)
    try {
      const { data } = await issueSharedFileDownloadTicket(receivingFile.id, password)
      downloadFromUrl(sharedFileDownloadUrl(data.ticket), receivingFile.fileName)
      closeReceive()
    } catch (err) {
      const { status, body } = downloadFailure(err)
      setPassword('')
      if (status === 429) {
        setLocked(true)
        setReceiveError(T.lockedFor(body.retryAfterMinutes ?? 1))
        loadFiles()
      } else if (status === 400 && body.remainingAttempts !== undefined) {
        setReceiveError(T.wrong(body.remainingAttempts))
      } else {
        setReceiveError(body.message ?? T.receiveFail)
      }
    } finally {
      setReceiving(false)
    }
  }

  const remove = async () => {
    if (!removing) return
    await deleteSharedFile(removing.id)
    const lastRowOfPage = list?.files.length === 1 && page > 0
    setRemoving(null)
    if (lastRowOfPage) setPage(page - 1)
    else loadFiles()
  }

  return (
    <div className="space-y-4">
      <div className="flex items-center justify-between gap-4">
        <p className="text-sm text-muted-foreground">{T.intro}</p>
        <div className="flex shrink-0 items-center gap-4">
          <RadioGroup
            value={secret ? 'secret' : 'general'}
            onValueChange={(v) => setSecret(v === 'secret')}
            disabled={uploading}
            className="flex items-center gap-4"
          >
            {(['general', 'secret'] as const).map((kind) => (
              <div key={kind} className="flex items-center gap-2">
                <RadioGroupItem value={kind} id={`shared-file-${kind}`} />
                <Label htmlFor={`shared-file-${kind}`} className="cursor-pointer whitespace-nowrap">{T[kind]}</Label>
              </div>
            ))}
          </RadioGroup>
          <Button variant="primary" disabled={uploading || !list} onClick={() => fileInput.current?.click()}>
            {uploading ? <Spinner /> : <Upload />}
            {uploadStatus ?? T.upload}
          </Button>
        </div>
        <Input ref={fileInput} type="file" className="hidden" onChange={onPick} />
      </div>

      {list && (
        <div className="flex items-start gap-2 rounded-lg border border-border bg-muted px-3 py-2 text-xs text-muted-foreground">
          <Info className="mt-0.5 size-4 shrink-0" /> {T.rules(list.rules)}
        </div>
      )}
      {failed && (
        <Alert variant="destructive" appearance="light" className="items-center">
          <AlertDescription>{T.loadFail}</AlertDescription>
          <Button variant="outline" size="sm" className="ms-auto" onClick={loadFiles}>{T.retry}</Button>
        </Alert>
      )}
      {actionError && (
        <Alert variant="destructive" appearance="light" className="items-center">
          <AlertDescription>{actionError}</AlertDescription>
          <Button variant="outline" size="sm" className="ms-auto" onClick={() => setActionError(null)}>{T.close}</Button>
        </Alert>
      )}
      {uploaded && !uploaded.password && (
        <Alert variant="success" appearance="light" className="items-center">
          <AlertDescription className="break-all">{T.uploadedGeneral(uploaded.fileName)}</AlertDescription>
          <Button variant="outline" size="sm" className="ms-auto" onClick={closeUploaded}>{T.close}</Button>
        </Alert>
      )}
      {uploaded?.password && (
        <Alert variant="info" appearance="light" className="items-start">
          <AlertDescription className="space-y-2">
            <p className="break-all font-semibold">{T.uploadedTitle(uploaded.fileName)}</p>
            <div className="flex flex-wrap items-center gap-2">
              <span className="select-all font-mono text-2xl font-bold tracking-widest text-foreground">
                {uploaded.password}
              </span>
              <Button variant="outline" size="sm" onClick={copyPassword}>
                {copyState === 'copied' ? <Check /> : <Copy />}
                {copyState === 'copied' ? T.copied : T.copy}
              </Button>
            </div>
            <p>{copyState === 'failed' ? T.copyFail : T.uploaded(uploaded.mailedTo ?? '')}</p>
          </AlertDescription>
          <Button variant="outline" size="sm" className="ms-auto" onClick={closeUploaded}>{T.close}</Button>
        </Alert>
      )}

      <Tabs value={tab} onValueChange={setTab}>
        <TabsList>
          <TabsTrigger value="files">{T.tabFiles}</TabsTrigger>
          <TabsTrigger value="logs">{T.tabLogs}</TabsTrigger>
        </TabsList>

        <TabsContent value="files">
          <Card className="overflow-hidden">
            <CardHeader className="py-2.5">
              <div className="flex flex-wrap items-center gap-2">
                <InputWrapper className="w-72">
                  <Search />
                  <Input
                    value={keywordInput}
                    onChange={(e) => setKeywordInput(e.target.value)}
                    onKeyDown={(e) => { if (e.key === 'Enter') applyKeyword() }}
                    placeholder={T.fileSearch}
                  />
                </InputWrapper>
                <Button variant="outline" size="sm" onClick={applyKeyword}>{T.search}</Button>
              </div>
            </CardHeader>
            <CardTable>
              <Table>
                <TableHeader className="bg-muted">
                  <TableRow>
                    {T.fileCols.map((c, i) => <TableHead key={i} className="whitespace-nowrap">{c}</TableHead>)}
                  </TableRow>
                </TableHeader>
                <TableBody>
                  {list === null && !failed && <TableMessageRow colSpan={T.fileCols.length} loading />}
                  {list?.files.length === 0 && (
                    <TableMessageRow colSpan={T.fileCols.length}>{keyword ? T.notFound : T.empty}</TableMessageRow>
                  )}
                  {list?.files.map((file) => (
                    <TableRow key={file.id}>
                      <TableCell className="font-semibold">
                        <span className="me-2 break-all">{file.fileName}</span>
                        {file.secret && <ToneBadge tone="info" className="me-1">{T.secret}</ToneBadge>}
                        {file.lockedUntil && <ToneBadge tone="warning">{T.locked}</ToneBadge>}
                      </TableCell>
                      <TableCell className="whitespace-nowrap">{sizeText(file.sizeBytes)}</TableCell>
                      <TableCell>{file.uploadedByEmail}</TableCell>
                      <TableCell className="whitespace-nowrap">{timeText(file.createdAt)}</TableCell>
                      <TableCell className="whitespace-nowrap text-right">
                        <Button
                          variant="outline"
                          size="sm"
                          disabled={receivingGeneralId === file.id}
                          onClick={() => openReceive(file)}
                        >
                          {receivingGeneralId === file.id ? <Spinner /> : <Download />}
                          {receivingGeneralId === file.id ? T.receiving : T.receive}
                        </Button>
                        {file.mine && (
                          <Button variant="ghost" size="sm" className="ms-1" onClick={() => setRemoving(file)}>
                            <Trash2 />
                            {T.remove}
                          </Button>
                        )}
                      </TableCell>
                    </TableRow>
                  ))}
                </TableBody>
              </Table>
            </CardTable>
            {list && list.totalPages > 1 && (
              <CardFooter className="justify-center py-2">
                <ListPagination page={list.page} totalPages={list.totalPages} onChange={setPage} />
              </CardFooter>
            )}
          </Card>
        </TabsContent>

        <TabsContent value="logs">
          <Card className="overflow-hidden">
            <CardHeader className="py-2.5">
              <div className="flex flex-wrap items-center gap-2">
                <InputWrapper className="w-72">
                  <Search />
                  <Input
                    value={logKeywordInput}
                    onChange={(e) => setLogKeywordInput(e.target.value)}
                    onKeyDown={(e) => { if (e.key === 'Enter') applyLogKeyword() }}
                    placeholder={T.logSearch}
                  />
                </InputWrapper>
                <Button variant="outline" size="sm" onClick={applyLogKeyword}>{T.search}</Button>
              </div>
            </CardHeader>
            <CardTable>
              <Table>
                <TableHeader className="bg-muted">
                  <TableRow>
                    {T.logCols.map((c) => <TableHead key={c} className="whitespace-nowrap">{c}</TableHead>)}
                  </TableRow>
                </TableHeader>
                <TableBody>
                  {logs === null && !failed && <TableMessageRow colSpan={T.logCols.length} loading />}
                  {logs?.logs.length === 0 && (
                    <TableMessageRow colSpan={T.logCols.length}>{logKeyword ? T.logsNotFound : T.logsEmpty}</TableMessageRow>
                  )}
                  {logs?.logs.map((log) => (
                    <TableRow key={log.id}>
                      <TableCell className="whitespace-nowrap">{timeText(log.createdAt)}</TableCell>
                      <TableCell>{log.memberEmail}</TableCell>
                      <TableCell className="break-all">{log.fileName}</TableCell>
                      <TableCell className="whitespace-nowrap">{ACTION_LABEL[log.action] ?? log.action}</TableCell>
                      <TableCell className="whitespace-nowrap font-mono text-xs">{log.clientIp ?? '-'}</TableCell>
                    </TableRow>
                  ))}
                </TableBody>
              </Table>
            </CardTable>
            {logs && logs.totalPages > 1 && (
              <CardFooter className="justify-center py-2">
                <ListPagination page={logs.page} totalPages={logs.totalPages} onChange={setLogPage} />
              </CardFooter>
            )}
          </Card>
        </TabsContent>
      </Tabs>

      <Dialog open={receivingFile !== null} onOpenChange={(o) => !receiving && !o && closeReceive()}>
        <DialogContent showCloseButton={!receiving}>
          <form onSubmit={receive}>
            <DialogHeader>
              <DialogTitle>{T.receiveTitle}</DialogTitle>
            </DialogHeader>
            <DialogBody className="space-y-3">
              <p className="break-all text-sm font-semibold">{receivingFile?.fileName}</p>
              <div className="space-y-1.5">
                <Label htmlFor="shared-file-password">{T.password}</Label>
                <Input
                  id="shared-file-password"
                  type="password"
                  autoComplete="off"
                  value={password}
                  disabled={locked || receiving}
                  onChange={(e) => setPassword(e.target.value)}
                />
              </div>
              {receiveError && (
                <Alert variant="destructive" appearance="light">
                  <AlertDescription>{receiveError}</AlertDescription>
                </Alert>
              )}
            </DialogBody>
            <DialogFooter>
              <Button type="button" variant="outline" disabled={receiving} onClick={closeReceive}>{T.close}</Button>
              <Button type="submit" variant="primary" disabled={!password || locked || receiving}>
                {receiving ? <Spinner /> : <Download />}
                {receiving ? T.receiving : T.receive}
              </Button>
            </DialogFooter>
          </form>
        </DialogContent>
      </Dialog>

      <ConfirmDialog
        open={removing !== null}
        onOpenChange={(o) => { if (!o) setRemoving(null) }}
        title={T.confirmTitle}
        description={removing ? T.confirm(removing.fileName) : undefined}
        confirmLabel={T.remove}
        confirmVariant="destructive"
        cancelLabel={T.close}
        onConfirm={remove}
        errorText={(e: unknown) => serverMessage(e) ?? T.deleteFail}
      />
    </div>
  )
}
