import StarterKit from '@tiptap/starter-kit'
import Underline from '@tiptap/extension-underline'
import TextAlign from '@tiptap/extension-text-align'
import { TableKit } from '@tiptap/extension-table'
import { EvidencePages } from './evidencePagesNode'

// 문서 편집기와 「한글」 탭 읽기 화면이 같은 노드를 알아야 한다. 편집기가 모르는 노드(표 등)가 든 판은 오류 없이 빈 문서로 바뀐다
export const documentContentExtensions = () => [
  StarterKit,
  Underline,
  TextAlign.configure({ types: ['heading', 'paragraph'] }),
  TableKit,
  EvidencePages,
]
