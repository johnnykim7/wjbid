/**
 * CR-207 관리자 권한 (T3-3 「관리자 권한」, T3-4 CR-207). 수퍼관리자만 연다.
 * 등급 탭은 등급과 등급마다 메뉴 권한을, 관리자 계정 탭은 관리자 계정의 등급과 관리자 추가, 해제를 다룬다.
 */
import { useCallback, useEffect, useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { Plus } from 'lucide-react'
import {
  Alert,
  AlertDescription,
  BusyButton,
  Button,
  Card,
  CardHeader,
  CardTable,
  CardToolbar,
  Checkbox,
  ConfirmDialog,
  Dialog,
  DialogBody,
  DialogContent,
  DialogFooter,
  DialogHeader,
  DialogTitle,
  FieldError,
  Input,
  Label,
  Select,
  SelectContent,
  SelectItem,
  SelectTrigger,
  SelectValue,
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
  toast,
} from '@therecommerce-develop/ds-ui'
import {
  addAdminAccount,
  changeAdminGrade,
  createAdminGrade,
  deleteAdminGrade,
  findAdminCandidate,
  getAdminAccounts,
  getAdminGrades,
  revokeAdminAccount,
  updateAdminGrade,
  type AdminAccount,
  type AdminCandidate,
  type AdminGrade,
} from '../api/client'
import { useAdminAccess } from '../components/adminAccessContext'
import { GRANTABLE_NAV, visibleNav } from '../components/adminMenus'
import { TableMessageRow } from '../components/LoadState'

const GRADE_NAME_MAX = 50

const T = {
  intro: '등급마다 열 수 있는 메뉴를 정하고, 관리자 계정에 등급을 붙입니다. 바꾼 권한은 그 관리자의 다음 화면 이동부터 적용됩니다.',
  tabGrades: '등급',
  tabAdmins: '관리자 계정',
  gradeCols: ['등급 이름', '메뉴 권한', '관리자 수', ''],
  allMenus: '모든 메뉴',
  noMenus: '없음',
  addGrade: '등급 추가',
  edit: '수정',
  remove: '삭제',
  gradeFormEdit: '등급 수정',
  gradeName: '등급 이름',
  gradeMenus: '메뉴 권한',
  nameRequired: '등급 이름을 넣으세요',
  cancel: '취소',
  save: '저장',
  gradeSaved: '등급을 저장했습니다',
  removeGradeTitle: '등급 삭제',
  removeGradeDesc: (name: string) => `${name} 등급을 삭제합니다. 되돌릴 수 없습니다.`,
  gradeRemoved: '등급을 삭제했습니다',
  gradesLoadFail: '등급 목록을 불러오지 못했습니다',
  adminCols: ['이메일', '담당자', '회사명', '등급', '최근 로그인', ''],
  addAdmin: '관리자 추가',
  revoke: '관리자 해제',
  revokeDesc: (email: string) => `${email} 계정은 고객으로 돌아가고 관리자 콘솔에 들어올 수 없습니다.`,
  revoked: '관리자에서 해제했습니다',
  gradeChanged: '등급을 바꿨습니다',
  adminsLoadFail: '관리자 목록을 불러오지 못했습니다',
  retry: '다시 시도',
  email: '이메일',
  find: '찾기',
  companyName: '회사명',
  contactPerson: '담당자',
  joinedOn: '가입일',
  grade: '등급',
  add: '추가',
  added: (email: string) => `${email} 계정을 관리자로 추가했습니다`,
}

/** 서버 오류 코드마다 보일 문구 (T3-4 CR-207 「오류 문구」) */
const ERROR_TEXT: Record<string, string> = {
  ADMIN_MENU_FORBIDDEN: '이 메뉴를 쓸 권한이 없습니다',
  ADMIN_GRADE_NAME_REQUIRED: '등급 이름을 넣으세요',
  ADMIN_GRADE_NAME_TOO_LONG: '등급 이름은 50자까지입니다',
  ADMIN_GRADE_NAME_DUPLICATE: '같은 이름의 등급이 있습니다',
  ADMIN_MENU_INVALID: '줄 수 없는 메뉴가 들어 있습니다',
  ADMIN_GRADE_SUPER_LOCKED: '수퍼관리자 등급은 수정하거나 삭제할 수 없습니다',
  ADMIN_GRADE_NOT_FOUND: '등급을 찾을 수 없습니다. 목록을 다시 불러옵니다',
  MEMBER_NOT_FOUND: '가입한 회원이 아닙니다',
  ALREADY_ADMIN: '이미 관리자인 계정입니다',
  ADMIN_PASSWORD_REQUIRED: '비밀번호가 없어 관리자 콘솔에 로그인할 수 없습니다. 고객 화면에서 비밀번호 재설정을 먼저 하세요',
  ADMIN_NOT_FOUND: '관리자 계정이 아닙니다. 목록을 다시 불러옵니다',
  LAST_SUPER_ADMIN: '수퍼관리자가 한 명은 남아야 합니다',
}
const FALLBACK_ERROR = '저장하지 못했습니다. 잠시 뒤 다시 시도하세요'

/** 칸 아래에 보이는 등급 이름 오류. 나머지는 창 맨 위 띠로 간다 */
const NAME_ERRORS = new Set(['ADMIN_GRADE_NAME_REQUIRED', 'ADMIN_GRADE_NAME_TOO_LONG', 'ADMIN_GRADE_NAME_DUPLICATE'])

type ErrorBody = { error?: string; adminCount?: number }

const errorBody = (e: unknown): ErrorBody | undefined =>
  (e as { response?: { data?: ErrorBody } })?.response?.data

const errorCode = (e: unknown) => errorBody(e)?.error

function errorText(e: unknown): string {
  const data = errorBody(e)
  if (data?.error === 'ADMIN_GRADE_IN_USE') return `이 등급을 쓰는 관리자 ${data.adminCount ?? 0}명의 등급을 먼저 바꾸세요`
  return (data?.error && ERROR_TEXT[data.error]) || FALLBACK_ERROR
}

const dateTime = (s?: string) => (s ? new Date(s).toLocaleString('ko-KR') : '-')
const date = (s?: string) => (s ? new Date(s).toLocaleDateString('ko-KR') : '-')

function gradeMenusText(g: AdminGrade) {
  if (g.superAdmin) return T.allMenus
  const labels = visibleNav(g.menus).map((n) => n.label)
  return labels.length ? labels.join(', ') : T.noMenus
}

export default function AdminPermissionsPage() {
  const navigate = useNavigate()
  const { state: access, reload: reloadAccess } = useAdminAccess()
  const myId = access.status === 'ready' ? access.me.memberId : null

  const [tab, setTab] = useState('grades')

  const [grades, setGrades] = useState<AdminGrade[] | null>(null)
  const [gradesFailed, setGradesFailed] = useState(false)
  const loadGrades = useCallback(() => {
    setGradesFailed(false)
    getAdminGrades()
      .then((res) => setGrades(res.data))
      .catch(() => setGradesFailed(true))
  }, [])
  useEffect(() => { loadGrades() }, [loadGrades])

  const [admins, setAdmins] = useState<AdminAccount[] | null>(null)
  const [adminsFailed, setAdminsFailed] = useState(false)
  const loadAdmins = useCallback(() => {
    setAdminsFailed(false)
    getAdminAccounts()
      .then((res) => setAdmins(res.data))
      .catch(() => setAdminsFailed(true))
  }, [])

  const changeTab = (next: string) => {
    setTab(next)
    // 관리자 표는 탭을 처음 열 때 읽는다
    if (next === 'admins' && admins === null && !adminsFailed) loadAdmins()
  }

  // 등급 창
  const [editing, setEditing] = useState<AdminGrade | 'new' | null>(null)
  const [gradeName, setGradeName] = useState('')
  const [gradeMenus, setGradeMenus] = useState<string[]>([])
  const [nameError, setNameError] = useState('')
  const [gradeFormError, setGradeFormError] = useState('')
  const [savingGrade, setSavingGrade] = useState(false)

  const openGradeForm = (g: AdminGrade | 'new') => {
    setEditing(g)
    setGradeName(g === 'new' ? '' : g.name)
    setGradeMenus(g === 'new' ? [] : g.menus)
    setNameError('')
    setGradeFormError('')
  }

  const toggleMenu = (menu: string, on: boolean) =>
    setGradeMenus((prev) => (on ? [...prev.filter((m) => m !== menu), menu] : prev.filter((m) => m !== menu)))

  const saveGrade = async () => {
    if (!editing) return
    setNameError('')
    setGradeFormError('')
    const name = gradeName.trim()
    if (!name) {
      setNameError(T.nameRequired)
      return
    }
    const body = { name, menus: GRANTABLE_NAV.map((n) => n.menu).filter((m) => gradeMenus.includes(m)) }
    setSavingGrade(true)
    try {
      if (editing === 'new') await createAdminGrade(body)
      else await updateAdminGrade(editing.id, body)
      setEditing(null)
      loadGrades()
      toast.success(T.gradeSaved)
    } catch (e) {
      const code = errorCode(e)
      if (code && NAME_ERRORS.has(code)) setNameError(errorText(e))
      else setGradeFormError(errorText(e))
      if (code === 'ADMIN_GRADE_NOT_FOUND') loadGrades()
    } finally {
      setSavingGrade(false)
    }
  }

  // 등급 지우기
  const [removingGrade, setRemovingGrade] = useState<AdminGrade | null>(null)
  const removeGrade = async () => {
    if (!removingGrade) return
    try {
      await deleteAdminGrade(removingGrade.id)
    } catch (e) {
      if (errorCode(e) === 'ADMIN_GRADE_NOT_FOUND') loadGrades()
      throw e
    }
    setRemovingGrade(null)
    loadGrades()
    toast.success(T.gradeRemoved)
  }

  // 관리자 등급 바꾸기. 고른 값은 서버가 받을 때까지만 따로 쥐고, 실패하면 버려 이전 값으로 돌아간다
  const [pendingGrade, setPendingGrade] = useState<Record<string, string>>({})
  const changeGrade = async (a: AdminAccount, gradeId: string) => {
    if (gradeId === a.gradeId) return
    setPendingGrade((p) => ({ ...p, [a.memberId]: gradeId }))
    try {
      const res = await changeAdminGrade(a.memberId, gradeId)
      setAdmins((list) => list?.map((x) => (x.memberId === a.memberId ? res.data : x)) ?? list)
      loadGrades()
      toast.success(T.gradeChanged)
      if (a.memberId === myId) reloadAccess()
    } catch (e) {
      toast.error(errorText(e))
      if (errorCode(e) === 'ADMIN_NOT_FOUND') loadAdmins()
      if (errorCode(e) === 'ADMIN_GRADE_NOT_FOUND') loadGrades()
    } finally {
      setPendingGrade((p) => {
        const next = { ...p }
        delete next[a.memberId]
        return next
      })
    }
  }

  // 관리자 해제
  const [revoking, setRevoking] = useState<AdminAccount | null>(null)
  const revoke = async () => {
    if (!revoking) return
    try {
      await revokeAdminAccount(revoking.memberId)
    } catch (e) {
      if (errorCode(e) === 'ADMIN_NOT_FOUND') loadAdmins()
      throw e
    }
    // 자기 계정을 풀었으면 이 콘솔을 더 쓸 수 없다
    if (revoking.memberId === myId) {
      localStorage.removeItem('adminToken')
      navigate('/login', { replace: true })
      return
    }
    setRevoking(null)
    loadAdmins()
    loadGrades()
    toast.success(T.revoked)
  }

  // 관리자 추가 창
  const [adding, setAdding] = useState(false)
  const [candidateEmail, setCandidateEmail] = useState('')
  const [candidate, setCandidate] = useState<AdminCandidate | null>(null)
  const [findError, setFindError] = useState('')
  const [finding, setFinding] = useState(false)
  const [addGradeId, setAddGradeId] = useState('')
  const [addError, setAddError] = useState('')
  const [submittingAdd, setSubmittingAdd] = useState(false)

  const clearCandidate = () => {
    setCandidate(null)
    setFindError('')
    setAddGradeId('')
    setAddError('')
  }

  const openAdd = () => {
    setAdding(true)
    setCandidateEmail('')
    clearCandidate()
  }

  const changeCandidateEmail = (v: string) => {
    setCandidateEmail(v)
    clearCandidate()
  }

  const find = async () => {
    const email = candidateEmail.trim()
    if (!email || finding) return
    clearCandidate()
    setFinding(true)
    try {
      const res = await findAdminCandidate(email)
      setCandidate(res.data)
    } catch (e) {
      setFindError(errorText(e))
    } finally {
      setFinding(false)
    }
  }

  const candidateBlock = candidate?.admin
    ? ERROR_TEXT.ALREADY_ADMIN
    : candidate && !candidate.hasPassword
      ? ERROR_TEXT.ADMIN_PASSWORD_REQUIRED
      : ''
  const canAdd = !!candidate && !candidateBlock && !!addGradeId

  const submitAdd = async () => {
    if (!candidate || !canAdd) return
    setAddError('')
    setSubmittingAdd(true)
    try {
      await addAdminAccount(candidate.memberId, addGradeId)
      setAdding(false)
      loadAdmins()
      loadGrades()
      toast.success(T.added(candidate.email))
    } catch (e) {
      setAddError(errorText(e))
      if (errorCode(e) === 'ADMIN_GRADE_NOT_FOUND') loadGrades()
    } finally {
      setSubmittingAdd(false)
    }
  }

  const gradeOptions = (
    <SelectContent>
      {grades?.map((g) => <SelectItem key={g.id} value={g.id}>{g.name}</SelectItem>)}
    </SelectContent>
  )

  return (
    <div className="space-y-4">
      <p className="text-sm text-muted-foreground">{T.intro}</p>

      <Tabs value={tab} onValueChange={changeTab}>
        <TabsList>
          <TabsTrigger value="grades">{T.tabGrades}</TabsTrigger>
          <TabsTrigger value="admins">{T.tabAdmins}</TabsTrigger>
        </TabsList>

        <TabsContent value="grades" className="space-y-4">
          {gradesFailed && (
            <Alert variant="destructive" appearance="light" className="items-center">
              <AlertDescription>{T.gradesLoadFail}</AlertDescription>
              <Button variant="outline" size="sm" className="ms-auto" onClick={loadGrades}>{T.retry}</Button>
            </Alert>
          )}
          <Card>
            <CardHeader className="py-2.5">
              <CardToolbar className="ms-auto">
                <Button variant="primary" onClick={() => openGradeForm('new')}>
                  <Plus />
                  {T.addGrade}
                </Button>
              </CardToolbar>
            </CardHeader>
            <CardTable>
              <Table>
                <TableHeader className="bg-muted">
                  <TableRow>
                    {T.gradeCols.map((c, i) => <TableHead key={i} className="whitespace-nowrap">{c}</TableHead>)}
                  </TableRow>
                </TableHeader>
                <TableBody>
                  {grades === null && !gradesFailed && <TableMessageRow colSpan={T.gradeCols.length} loading />}
                  {grades?.map((g) => (
                    <TableRow key={g.id}>
                      <TableCell className="whitespace-nowrap font-semibold">{g.name}</TableCell>
                      <TableCell className={g.menus.length || g.superAdmin ? 'whitespace-nowrap' : 'whitespace-nowrap text-muted-foreground'}>
                        {gradeMenusText(g)}
                      </TableCell>
                      <TableCell className="w-24 whitespace-nowrap text-right font-semibold">{g.adminCount}</TableCell>
                      <TableCell className="w-40 whitespace-nowrap text-right">
                        {!g.superAdmin && (
                          <>
                            <Button variant="ghost" size="sm" onClick={() => openGradeForm(g)}>{T.edit}</Button>
                            <Button variant="ghost" size="sm" className="text-destructive" onClick={() => setRemovingGrade(g)}>
                              {T.remove}
                            </Button>
                          </>
                        )}
                      </TableCell>
                    </TableRow>
                  ))}
                </TableBody>
              </Table>
            </CardTable>
          </Card>
        </TabsContent>

        <TabsContent value="admins" className="space-y-4">
          {adminsFailed && (
            <Alert variant="destructive" appearance="light" className="items-center">
              <AlertDescription>{T.adminsLoadFail}</AlertDescription>
              <Button variant="outline" size="sm" className="ms-auto" onClick={loadAdmins}>{T.retry}</Button>
            </Alert>
          )}
          <Card>
            <CardHeader className="py-2.5">
              <CardToolbar className="ms-auto">
                <Button variant="primary" onClick={openAdd}>
                  <Plus />
                  {T.addAdmin}
                </Button>
              </CardToolbar>
            </CardHeader>
            <CardTable>
              <Table>
                <TableHeader className="bg-muted">
                  <TableRow>
                    {T.adminCols.map((c, i) => <TableHead key={i} className="whitespace-nowrap">{c}</TableHead>)}
                  </TableRow>
                </TableHeader>
                <TableBody>
                  {admins === null && !adminsFailed && <TableMessageRow colSpan={T.adminCols.length} loading />}
                  {admins?.map((a) => {
                    const pending = pendingGrade[a.memberId]
                    const shown = pending ?? a.gradeId
                    return (
                      <TableRow key={a.memberId}>
                        <TableCell className="whitespace-nowrap font-medium">{a.email}</TableCell>
                        <TableCell className="whitespace-nowrap">{a.contactPerson || '-'}</TableCell>
                        <TableCell className="whitespace-nowrap">{a.companyName || '-'}</TableCell>
                        <TableCell className="w-48">
                          <Select
                            value={shown}
                            onValueChange={(v) => changeGrade(a, v)}
                            disabled={pending !== undefined || !grades}
                          >
                            <SelectTrigger aria-label={`${a.email} ${T.grade}`} className="min-w-40 whitespace-nowrap">
                              <SelectValue>{grades?.find((g) => g.id === shown)?.name ?? a.gradeName}</SelectValue>
                            </SelectTrigger>
                            {gradeOptions}
                          </Select>
                        </TableCell>
                        <TableCell className="whitespace-nowrap text-muted-foreground">{dateTime(a.lastLoginAt)}</TableCell>
                        <TableCell className="w-28 whitespace-nowrap text-right">
                          <Button variant="ghost" size="sm" className="text-destructive" onClick={() => setRevoking(a)}>
                            {T.revoke}
                          </Button>
                        </TableCell>
                      </TableRow>
                    )
                  })}
                </TableBody>
              </Table>
            </CardTable>
          </Card>
        </TabsContent>
      </Tabs>

      <Dialog open={editing !== null} onOpenChange={(o) => !savingGrade && !o && setEditing(null)}>
        <DialogContent showCloseButton={!savingGrade}>
          <DialogHeader>
            <DialogTitle>{editing === 'new' ? T.addGrade : T.gradeFormEdit}</DialogTitle>
          </DialogHeader>
          <DialogBody className="space-y-4">
            {gradeFormError && (
              <Alert variant="destructive" appearance="light">
                <AlertDescription>{gradeFormError}</AlertDescription>
              </Alert>
            )}
            <div className="space-y-1">
              <Label htmlFor="grade-name">
                {T.gradeName}<span className="ml-0.5 text-destructive">*</span>
              </Label>
              <Input
                id="grade-name"
                value={gradeName}
                maxLength={GRADE_NAME_MAX}
                onChange={(e) => setGradeName(e.target.value)}
                aria-invalid={!!nameError}
                aria-describedby={nameError ? 'grade-name-error' : undefined}
              />
              {nameError && <FieldError id="grade-name-error">{nameError}</FieldError>}
            </div>
            <fieldset className="space-y-2">
              <legend className="text-sm font-medium">{T.gradeMenus}</legend>
              <div className="grid grid-cols-2 gap-x-4 gap-y-2.5 sm:grid-cols-3">
                {GRANTABLE_NAV.map((n) => (
                  <div key={n.menu} className="flex items-center gap-2">
                    <Checkbox
                      id={`grade-menu-${n.menu}`}
                      checked={gradeMenus.includes(n.menu)}
                      onCheckedChange={(v) => toggleMenu(n.menu, v === true)}
                    />
                    <Label htmlFor={`grade-menu-${n.menu}`} className="cursor-pointer font-normal">{n.label}</Label>
                  </div>
                ))}
              </div>
            </fieldset>
          </DialogBody>
          <DialogFooter>
            <Button variant="ghost" onClick={() => setEditing(null)} disabled={savingGrade}>{T.cancel}</Button>
            <BusyButton variant="primary" onClick={saveGrade} busy={savingGrade}>{T.save}</BusyButton>
          </DialogFooter>
        </DialogContent>
      </Dialog>

      <Dialog open={adding} onOpenChange={(o) => !submittingAdd && !o && setAdding(false)}>
        <DialogContent showCloseButton={!submittingAdd}>
          <DialogHeader>
            <DialogTitle>{T.addAdmin}</DialogTitle>
          </DialogHeader>
          <DialogBody className="space-y-4">
            {addError && (
              <Alert variant="destructive" appearance="light">
                <AlertDescription>{addError}</AlertDescription>
              </Alert>
            )}
            <div className="space-y-1">
              <Label htmlFor="admin-candidate-email">{T.email}</Label>
              <div className="flex gap-2">
                <Input
                  id="admin-candidate-email"
                  type="email"
                  value={candidateEmail}
                  disabled={submittingAdd}
                  onChange={(e) => changeCandidateEmail(e.target.value)}
                  onKeyDown={(e) => { if (e.key === 'Enter') find() }}
                />
                <BusyButton
                  variant="outline"
                  onClick={find}
                  busy={finding}
                  disabled={!candidateEmail.trim() || submittingAdd}
                >
                  {T.find}
                </BusyButton>
              </div>
              {findError && <FieldError>{findError}</FieldError>}
            </div>
            {candidate && (
              <div className="space-y-3 rounded-md border p-3">
                <dl className="grid grid-cols-[5rem_1fr] gap-y-1.5 text-sm">
                  <dt className="text-muted-foreground">{T.companyName}</dt>
                  <dd>{candidate.companyName || '-'}</dd>
                  <dt className="text-muted-foreground">{T.contactPerson}</dt>
                  <dd>{candidate.contactPerson || '-'}</dd>
                  <dt className="text-muted-foreground">{T.joinedOn}</dt>
                  <dd>{date(candidate.createdAt)}</dd>
                </dl>
                {candidateBlock ? (
                  <FieldError>{candidateBlock}</FieldError>
                ) : (
                  <div className="space-y-1">
                    <Label htmlFor="admin-candidate-grade">{T.grade}</Label>
                    <Select value={addGradeId} onValueChange={setAddGradeId} disabled={submittingAdd}>
                      <SelectTrigger id="admin-candidate-grade">
                        <SelectValue />
                      </SelectTrigger>
                      {gradeOptions}
                    </Select>
                  </div>
                )}
              </div>
            )}
          </DialogBody>
          <DialogFooter>
            <Button variant="ghost" onClick={() => setAdding(false)} disabled={submittingAdd}>{T.cancel}</Button>
            <BusyButton variant="primary" onClick={submitAdd} busy={submittingAdd} disabled={!canAdd}>{T.add}</BusyButton>
          </DialogFooter>
        </DialogContent>
      </Dialog>

      <ConfirmDialog
        open={removingGrade !== null}
        onOpenChange={(o) => { if (!o) setRemovingGrade(null) }}
        title={T.removeGradeTitle}
        description={removingGrade ? T.removeGradeDesc(removingGrade.name) : undefined}
        confirmLabel={T.remove}
        confirmVariant="destructive"
        onConfirm={removeGrade}
        errorText={errorText}
      />

      <ConfirmDialog
        open={revoking !== null}
        onOpenChange={(o) => { if (!o) setRevoking(null) }}
        title={T.revoke}
        description={revoking ? T.revokeDesc(revoking.email) : undefined}
        confirmLabel={T.revoke}
        confirmVariant="destructive"
        onConfirm={revoke}
        errorText={errorText}
      />
    </div>
  )
}
