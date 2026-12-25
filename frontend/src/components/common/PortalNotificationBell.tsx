import React, { useEffect, useRef, useState } from 'react';
import { Bell, AlertTriangle, CheckCircle2, Compass, Stamp, Building2, HeadphonesIcon, QrCode, RefreshCw } from 'lucide-react';
import { useNavigate } from 'react-router-dom';
import { tourService } from '../../services/tourService';
import { visaService } from '../../services/visaService';
import { bookingService } from '../../services/bookingService';
import { adminService } from '../../services/adminService';
import { vendorApplicationService } from '../../services/vendorApplicationService';
import { contactService } from '../../services/contactService';
import { TourStatus } from '../../types/tour';
import { useRefetchOnFocus } from '../../hooks/useRefetchOnFocus';

interface PortalAlertItem {
  id: string;
  title: string;
  description: string;
  path: string;
  severity: 'danger' | 'warning' | 'info';
  icon: 'tour' | 'visa' | 'booking' | 'vendor' | 'contact';
}

interface PortalNotificationBellProps {
  role: 'VENDOR' | 'ADMIN';
  variant?: 'light' | 'dark';
}

export const PortalNotificationBell: React.FC<PortalNotificationBellProps> = ({
  role,
  variant = 'light',
}) => {
  const navigate = useNavigate();
  const [open, setOpen] = useState(false);
  const [loading, setLoading] = useState(false);
  const [alerts, setAlerts] = useState<PortalAlertItem[]>([]);
  const containerRef = useRef<HTMLDivElement>(null);

  const loadAlerts = async () => {
    setLoading(true);
    try {
      const next: PortalAlertItem[] = [];

      if (role === 'VENDOR') {
        const [toursRes, visasRes, bookingsRes] = await Promise.allSettled([
          tourService.getMyTours(),
          visaService.getAllApplications(),
          bookingService.getVendorBookings(),
        ]);

        if (toursRes.status === 'fulfilled' && Array.isArray(toursRes.value?.data)) {
          const rejectedTours = toursRes.value.data.filter((t) => t.status === TourStatus.REJECTED);
          rejectedTours.forEach((t) => {
            next.push({
              id: `tour-rej-${t.id}`,
              title: `Tour bị Admin từ chối: ${t.title}`,
              description: t.rejectionReason
                ? `Lý do: ${t.rejectionReason}`
                : 'Vui lòng chỉnh sửa thông tin tour và gửi duyệt lại.',
              path: `/vendor/tours/${t.id}/edit`,
              severity: 'danger',
              icon: 'tour',
            });
          });
        }

        if (visasRes.status === 'fulfilled' && Array.isArray(visasRes.value)) {
          const pendingVisas = visasRes.value.filter(
            (v) => v.status === 'REVIEWING' || v.status === 'SUBMITTED'
          );
          if (pendingVisas.length > 0) {
            next.push({
              id: 'vendor-visas-pending',
              title: `${pendingVisas.length} hồ sơ Visa khách đang chờ sơ duyệt`,
              description: 'Kiểm tra bản mềm hộ chiếu/CCCD của khách để kịp hạn nộp Lãnh sự.',
              path: '/vendor/visas',
              severity: 'warning',
              icon: 'visa',
            });
          }
        }

        if (bookingsRes.status === 'fulfilled' && Array.isArray(bookingsRes.value?.data)) {
          const awaitingRefund = bookingsRes.value.data.filter(
            (b) => b.status === 'CANCELLED' && Number(b.paidAmount || 0) > 0
          );
          if (awaitingRefund.length > 0) {
            next.push({
              id: 'vendor-refunds-pending',
              title: `${awaitingRefund.length} đơn đã hủy cần đối soát hoàn tiền`,
              description: 'Vui lòng mở mục Đơn Đặt để xử lý hoàn tiền và chốt sổ sách.',
              path: '/vendor/bookings',
              severity: 'warning',
              icon: 'booking',
            });
          }
        }
      } else {
        const [appsRes, toursRes, contactsRes] = await Promise.allSettled([
          vendorApplicationService.getAllApplications('PENDING_REVIEW'),
          adminService.getTours(TourStatus.PENDING_APPROVAL),
          contactService.getAdminMessages(),
        ]);

        if (appsRes.status === 'fulfilled' && Array.isArray(appsRes.value?.data) && appsRes.value.data.length > 0) {
          next.push({
            id: 'admin-vendor-apps',
            title: `${appsRes.value.data.length} hồ sơ đăng ký Đối tác (Vendor) chờ duyệt`,
            description: 'Kiểm tra giấy phép kinh doanh & thông tin pháp lý để phê duyệt.',
            path: '/admin/vendor-approvals',
            severity: 'warning',
            icon: 'vendor',
          });
        }

        if (toursRes.status === 'fulfilled' && Array.isArray(toursRes.value?.data) && toursRes.value.data.length > 0) {
          next.push({
            id: 'admin-pending-tours',
            title: `${toursRes.value.data.length} tour du lịch mới chờ kiểm duyệt`,
            description: 'Xem nội dung, hình ảnh và giá bán trước khi cho phép hiển thị công khai.',
            path: '/admin/tours',
            severity: 'info',
            icon: 'tour',
          });
        }

        if (contactsRes.status === 'fulfilled' && Array.isArray(contactsRes.value?.data)) {
          const newContacts = contactsRes.value.data.filter((c) => c.status === 'NEW');
          if (newContacts.length > 0) {
            next.push({
              id: 'admin-new-contacts',
              title: `${newContacts.length} tin nhắn CSKH mới chưa phản hồi`,
              description: `Gần nhất: "${newContacts[0].subject}" từ ${newContacts[0].fullName}`,
              path: '/admin/contacts',
              severity: 'danger',
              icon: 'contact',
            });
          }
        }
      }

      setAlerts(next);
    } catch {
      // ignore transient network errors
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    void loadAlerts();
    const onRefresh = () => void loadAlerts();
    window.addEventListener('smarttravel_vendor_apps_updated', onRefresh);
    window.addEventListener('smarttravel_admin_alerts_updated', onRefresh);
    return () => {
      window.removeEventListener('smarttravel_vendor_apps_updated', onRefresh);
      window.removeEventListener('smarttravel_admin_alerts_updated', onRefresh);
    };
  }, [role]);

  useRefetchOnFocus(() => {
    void loadAlerts();
  }, 3000);

  useEffect(() => {
    const onClickOutside = (e: MouseEvent) => {
      if (containerRef.current && !containerRef.current.contains(e.target as Node)) {
        setOpen(false);
      }
    };
    document.addEventListener('mousedown', onClickOutside);
    return () => document.removeEventListener('mousedown', onClickOutside);
  }, []);

  const renderIcon = (icon: PortalAlertItem['icon']) => {
    switch (icon) {
      case 'tour':
        return <Compass className="h-4 w-4" />;
      case 'visa':
        return <Stamp className="h-4 w-4" />;
      case 'vendor':
        return <Building2 className="h-4 w-4" />;
      case 'contact':
        return <HeadphonesIcon className="h-4 w-4" />;
      default:
        return <QrCode className="h-4 w-4" />;
    }
  };

  const count = alerts.length;

  return (
    <div ref={containerRef} className="relative">
      <button
        type="button"
        onClick={() => {
          setOpen((v) => !v);
          if (!open) void loadAlerts();
        }}
        className={`relative p-2 rounded-xl transition cursor-pointer ${
          variant === 'dark'
            ? 'bg-white/10 hover:bg-white/20 text-white'
            : 'bg-white border border-slate-200 hover:bg-slate-50 text-slate-700 shadow-sm'
        }`}
        title="Thông báo vận hành"
        aria-label="Thông báo vận hành"
      >
        <Bell className="h-4 w-4" />
        {count > 0 && (
          <span className="absolute -top-1 -right-1 min-w-[18px] h-[18px] px-1 rounded-full bg-rose-600 text-white text-[10px] font-black flex items-center justify-center shadow">
            {count > 9 ? '9+' : count}
          </span>
        )}
      </button>

      {open && (
        <div className="absolute right-0 mt-2 w-80 sm:w-96 rounded-2xl bg-white border border-slate-200 shadow-2xl z-50 overflow-hidden text-slate-900">
          <div className="flex items-center justify-between px-4 py-3 border-b border-slate-100 bg-slate-50">
            <div>
              <h4 className="text-xs font-extrabold text-slate-900">
                Thông Báo {role === 'ADMIN' ? 'Quản Trị' : 'Đại Lý'} ({count})
              </h4>
              <p className="text-[10px] text-slate-500">Cập nhật trực tiếp từ dữ liệu hệ thống</p>
            </div>
            <button
              type="button"
              onClick={() => void loadAlerts()}
              className="p-1.5 rounded-lg text-slate-500 hover:text-slate-900 hover:bg-slate-200/60 transition cursor-pointer"
              title="Làm mới"
            >
              <RefreshCw className={`h-3.5 w-3.5 ${loading ? 'animate-spin' : ''}`} />
            </button>
          </div>

          <div className="max-h-80 overflow-y-auto divide-y divide-slate-100">
            {alerts.length === 0 ? (
              <div className="p-6 text-center text-xs text-slate-500 space-y-1.5">
                <CheckCircle2 className="h-7 w-7 text-emerald-500 mx-auto" />
                <p className="font-semibold text-slate-700">Mọi tác vụ đều đã được xử lý!</p>
                <p className="text-[11px]">Hiện không có cảnh báo hoặc yêu cầu tồn đọng nào.</p>
              </div>
            ) : (
              alerts.map((item) => (
                <button
                  key={item.id}
                  type="button"
                  onClick={() => {
                    setOpen(false);
                    navigate(item.path);
                  }}
                  className="w-full text-left p-3.5 hover:bg-slate-50 transition flex items-start gap-3 cursor-pointer"
                >
                  <div
                    className={`mt-0.5 h-8 w-8 rounded-xl flex items-center justify-center shrink-0 ${
                      item.severity === 'danger'
                        ? 'bg-rose-100 text-rose-600'
                        : item.severity === 'warning'
                          ? 'bg-amber-100 text-amber-700'
                          : 'bg-sky-100 text-sky-600'
                    }`}
                  >
                    {item.severity === 'danger' ? <AlertTriangle className="h-4 w-4" /> : renderIcon(item.icon)}
                  </div>
                  <div className="min-w-0 flex-1">
                    <div className="text-xs font-bold text-slate-900 leading-snug">{item.title}</div>
                    <p className="text-[11px] text-slate-600 mt-0.5 line-clamp-2">{item.description}</p>
                  </div>
                </button>
              ))
            )}
          </div>
        </div>
      )}
    </div>
  );
};
