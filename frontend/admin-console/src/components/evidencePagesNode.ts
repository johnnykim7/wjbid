import { Node, mergeAttributes } from '@tiptap/react'
import { pageRange } from './proposalPlanning'

/**
 * 붙임 노드 (CR-173 2회차, BIZ-137). 문서 PDF 가 이 자리에 고객 서류의 그 쪽을 원본 그대로 잇는다.
 * 편집기가 모르는 노드는 불러올 때 버려져 저장하면 붙임이 사라지므로 노드로 등록한다.
 * 쪽은 기획이 정하므로 편집기에서는 고칠 수 없고 지울 수만 있다.
 */
export const EvidencePages = Node.create({
  name: 'evidencePages',
  group: 'block',
  atom: true,
  selectable: true,
  draggable: false,

  addAttributes() {
    return {
      reqId: { default: null },
      clientDocumentId: { default: null },
      fileName: { default: null },
      pageFrom: { default: null },
      pageTo: { default: null },
    }
  },

  parseHTML() {
    return [{ tag: 'div[data-type="evidence-pages"]' }]
  },

  renderHTML({ node, HTMLAttributes }) {
    const { fileName, pageFrom, pageTo } = node.attrs
    return [
      'div',
      mergeAttributes(HTMLAttributes, {
        'data-type': 'evidence-pages',
        contenteditable: 'false',
        class: 'not-prose my-2 rounded border border-dashed border-border bg-muted px-3 py-2 text-xs text-muted-foreground',
      }),
      `붙임: ${fileName ?? ''} ${pageRange(pageFrom, pageTo)}`,
    ]
  },
})
