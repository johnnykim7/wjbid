import { BrowserRouter, Routes, Route, Navigate } from 'react-router-dom'
import Layout from './components/Layout'
import { AdminAccessProvider } from './components/AdminAccess'
import LoginPage from './pages/LoginPage'
import DashboardPage from './pages/DashboardPage'
import MemberAdminPage from './pages/MemberAdminPage'
import BidRequestAdminPage from './pages/BidRequestAdminPage'
import CollectionPage from './pages/CollectionPage'
import BaseAdminPage from './pages/BaseAdminPage'
import SitePhotoAdminPage from './pages/SitePhotoAdminPage'
import SharedFilePage from './pages/SharedFilePage'
import DocumentTemplatePage from './pages/DocumentTemplatePage'
import DocumentEditPage from './pages/DocumentEditPage'
import ProposalTreePage from './pages/ProposalTreePage'
import BidRequestDetailPage from './pages/BidRequestDetailPage'
import OpportunityAdminPage from './pages/OpportunityAdminPage'
import OpportunityAdminDetailPage from './pages/OpportunityAdminDetailPage'
import NoticeAdminPage from './pages/NoticeAdminPage'
import NoticeAdminDetailPage from './pages/NoticeAdminDetailPage'
import RfpSamplePage from './pages/RfpSamplePage'
import RfpSampleDetailPage from './pages/RfpSampleDetailPage'
import InquiryAdminPage from './pages/InquiryAdminPage'
import InquiryAdminDetailPage from './pages/InquiryAdminDetailPage'
import AdminPermissionsPage from './pages/AdminPermissionsPage'

function ProtectedRoute({ children }: { children: React.ReactNode }) {
  const token = localStorage.getItem('adminToken')
  if (!token) return <Navigate to="/login" replace />
  return <>{children}</>
}

export default function App() {
  return (
    <BrowserRouter basename={import.meta.env.BASE_URL}>
      <Routes>
        <Route path="/login" element={<LoginPage />} />

        <Route
          path="/"
          element={
            <ProtectedRoute>
              <AdminAccessProvider>
                <Layout />
              </AdminAccessProvider>
            </ProtectedRoute>
          }
        >
          <Route index element={<DashboardPage />} />
          <Route path="members" element={<MemberAdminPage />} />
          <Route path="bid-requests" element={<BidRequestAdminPage />} />
          <Route path="bid-requests/:id" element={<BidRequestDetailPage />} />
          <Route path="opportunities" element={<OpportunityAdminPage />} />
          <Route path="opportunities/:id" element={<OpportunityAdminDetailPage />} />
          <Route path="notices" element={<NoticeAdminPage />} />
          <Route path="notices/:id" element={<NoticeAdminDetailPage />} />
          <Route path="collection" element={<CollectionPage />} />
          <Route path="bases" element={<BaseAdminPage />} />
          <Route path="site-photos" element={<SitePhotoAdminPage />} />
          <Route path="templates" element={<DocumentTemplatePage />} />
          <Route path="rfp-samples" element={<RfpSamplePage />} />
          <Route path="rfp-samples/:id" element={<RfpSampleDetailPage />} />
          <Route path="shared-files" element={<SharedFilePage />} />
          <Route path="inquiries" element={<InquiryAdminPage />} />
          <Route path="inquiries/:id" element={<InquiryAdminDetailPage />} />
          <Route path="admin-permissions" element={<AdminPermissionsPage />} />
          <Route path="documents/:id/edit" element={<DocumentEditPage />} />
          <Route path="documents/:id/sections" element={<ProposalTreePage />} />
        </Route>

        <Route path="*" element={<Navigate to="/" replace />} />
      </Routes>
    </BrowserRouter>
  )
}
