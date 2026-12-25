import React, { useEffect, useState } from 'react';
import { Compass, Plus, Search, Edit, CalendarDays, Trash2, Archive, CheckCircle2, Sparkles, Clock, XCircle, AlertTriangle } from 'lucide-react';
import { Link, useNavigate, useSearchParams } from 'react-router-dom';
import { tourService } from '../../services/tourService';
import { tourScheduleService } from '../../services/tourScheduleService';
import { Tour, TourStatus } from '../../types/tour';
import { AdminSentimentModal } from '../../components/admin/AdminSentimentModal';
import { useRefetchOnFocus } from '../../hooks/useRefetchOnFocus';

export const VendorTourListPage: React.FC = () => {
  const navigate = useNavigate();
  const [searchParams, setSearchParams] = useSearchParams();
  const validTabs = ['ACTIVE', 'PENDING_APPROVAL', 'REJECTED', 'ARCHIVED', 'ALL'] as const;
  type LifecycleTab = (typeof validTabs)[number];
  const initialTabParam = searchParams.get('tab') as LifecycleTab | null;
  const [tours, setTours] = useState<Tour[]>([]);
  const [loading, setLoading] = useState(true);
  const [searchQuery, setSearchQuery] = useState('');
  const [categoryFilter, setCategoryFilter] = useState<string>('ALL');
  const [lifecycleFilter, setLifecycleFilter] = useState<LifecycleTab>(
    initialTabParam && validTabs.includes(initialTabParam) ? initialTabParam : 'ACTIVE'
  );

  useEffect(() => {
    const tabParam = searchParams.get('tab') as LifecycleTab | null;
    if (tabParam && validTabs.includes(tabParam) && tabParam !== lifecycleFilter) {
      setLifecycleFilter(tabParam);
    }
  }, [searchParams]);
  const [sentimentTour, setSentimentTour] = useState<{ id?: number; title: string } | null>(null);
  const [showSentimentModal, setShowSentimentModal] = useState<boolean>(false);
  const [, setScheduleTick] = useState(0);

  useEffect(() => {
    fetchMyTours();
    const onSchedulesUpdated = () => setScheduleTick((n) => n + 1);
    window.addEventListener('tour_schedules_updated', onSchedulesUpdated);
    return () => window.removeEventListener('tour_schedules_updated', onSchedulesUpdated);
  }, []);

  useRefetchOnFocus(() => {
    void fetchMyTours();
  }, 3000);

  const fetchMyTours = async () => {
    setLoading(true);
    try {
      const res = await tourService.getMyTours();
      if (res.data) {
        setTours(res.data);
      }
    } catch (err) {
      console.error('Lỗi khi tải danh sách tour vendor:', err);
    } finally {
      setLoading(false);
    }
  };

  const handleDeleteTour = async (tourId: number, title: string) => {
    if (window.confirm(`Bạn có chắc chắn muốn xóa tour "${title}" khỏi hệ thống?`)) {
      try {
        await tourService.deleteTour(tourId);
        setTours((prev) => prev.filter((t) => t.id !== tourId));
      } catch (err: any) {
        alert(err?.response?.data?.message || 'Không thể xóa tour. Vui lòng thử lại.');
      }
    }
  };

  const countRejected = tours.filter((t) => t.status === TourStatus.REJECTED).length;
  const countPending = tours.filter((t) => t.status === TourStatus.PENDING_APPROVAL).length;

  const filteredTours = tours.filter((t) => {
    const allSchedules = tourScheduleService.getSchedulesForTour(t.id);
    const hasUpcoming = tourScheduleService.hasUpcomingSchedule(t.id);
    const hasOnlyPastSchedules = allSchedules.length > 0 && !hasUpcoming;
    const isRejected = t.status === TourStatus.REJECTED;
    const isPending = t.status === TourStatus.PENDING_APPROVAL;
    const isActiveApproved = t.status === TourStatus.ACTIVE || (t.status as any) === 'APPROVED';

    // P1-07: Tour ACTIVE mới duyệt chưa có lịch nào vẫn nằm ở tab ACTIVE (kèm nhãn nhắc thêm lịch), không đẩy sang ARCHIVED
    const matchesLifecycle =
      lifecycleFilter === 'ALL' ||
      (lifecycleFilter === 'ACTIVE' && isActiveApproved && !hasOnlyPastSchedules) ||
      (lifecycleFilter === 'PENDING_APPROVAL' && isPending) ||
      (lifecycleFilter === 'REJECTED' && isRejected) ||
      (lifecycleFilter === 'ARCHIVED' && isActiveApproved && hasOnlyPastSchedules);

    const matchesCat = categoryFilter === 'ALL' || (t.category as any) === categoryFilter;
    const q = searchQuery.toLowerCase();
    const matchesSearch =
      !q ||
      t.title.toLowerCase().includes(q) ||
      (t.tourCode && t.tourCode.toLowerCase().includes(q)) ||
      (t.departureLocation && t.departureLocation.toLowerCase().includes(q));

    return matchesLifecycle && matchesCat && matchesSearch;
  });

  return (
    <div className="mx-auto max-w-7xl space-y-8">
      {/* Header Bar */}
      <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-4">
        <div>
          <h1 className="text-3xl font-extrabold text-slate-900 flex items-center gap-3">
            <Compass className="h-8 w-8 text-emerald-600" /> Quản Lý Tour Du Lịch
          </h1>
          <p className="mt-1 text-sm text-slate-600">
            Danh sách tất cả các sản phẩm tour du lịch do đại lý của bạn đăng bán
          </p>
        </div>
        <div className="flex items-center gap-2.5">
          <Link
            to="/vendor/tours/create"
            className="flex items-center gap-1.5 rounded-xl bg-[#0B3B49] px-5 py-2.5 text-xs font-bold text-white hover:bg-[#0F5264] transition shadow-sm"
          >
            <Plus className="h-4 w-4 text-[#5EEAD4]" /> Thêm Tour Mới
          </Link>
        </div>
      </div>

      {/* LIFECYCLE & MODERATION TABS */}
      <div className="flex flex-wrap items-center gap-2">
        {[
          { id: 'ACTIVE', label: 'Đang Mở Bán', icon: CheckCircle2, color: 'text-emerald-500', count: undefined },
          { id: 'PENDING_APPROVAL', label: 'Chờ Admin Duyệt', icon: Clock, color: 'text-amber-500', count: countPending },
          { id: 'REJECTED', label: 'Bị Từ Chối', icon: XCircle, color: 'text-rose-500', count: countRejected },
          { id: 'ARCHIVED', label: 'Đã Kết Thúc', icon: Archive, color: 'text-slate-500', count: undefined },
          { id: 'ALL', label: 'Tất Cả Tour', icon: Compass, color: 'text-sky-500', count: tours.length },
        ].map((tab) => {
          const IconC = tab.icon;
          return (
            <button
              key={tab.id}
              onClick={() => {
                const nextTab = tab.id as LifecycleTab;
                setLifecycleFilter(nextTab);
                setSearchParams(nextTab === 'ACTIVE' ? {} : { tab: nextTab }, { replace: true });
              }}
              className={`px-4 py-2.5 rounded-2xl text-xs font-bold transition flex items-center gap-2 cursor-pointer ${
                lifecycleFilter === tab.id
                  ? 'bg-[#0B3B49] text-white shadow-md'
                  : 'text-slate-600 hover:bg-slate-100 bg-white border border-slate-200'
              }`}
            >
              <IconC className={`h-4 w-4 ${lifecycleFilter === tab.id ? 'text-[#5EEAD4]' : tab.color}`} />
              <span>{tab.label}</span>
              {tab.count !== undefined && tab.count > 0 && (
                <span
                  className={`px-1.5 py-0.5 rounded-full text-[10px] font-black ${
                    tab.id === 'REJECTED'
                      ? 'bg-rose-600 text-white'
                      : lifecycleFilter === tab.id
                        ? 'bg-white/20 text-white'
                        : 'bg-slate-100 text-slate-700'
                  }`}
                >
                  {tab.count}
                </span>
              )}
            </button>
          );
        })}
      </div>

      {/* FILTER & SEARCH BAR */}
      <div className="flex flex-col md:flex-row items-center justify-between gap-4 bg-white p-4 rounded-2xl border border-slate-200 shadow-sm">
        <div className="flex items-center gap-2 overflow-x-auto w-full md:w-auto">
          {[
            { id: 'ALL', label: 'Tất cả phân loại' },
            { id: 'DOMESTIC', label: 'Trong Nước' },
            { id: 'NUOC_NGOAI', label: 'Nước Ngoài' },
          ].map((cat) => (
            <button
              key={cat.id}
              onClick={() => setCategoryFilter(cat.id)}
              className={`px-4 py-2 rounded-xl text-xs font-bold whitespace-nowrap transition ${
                categoryFilter === cat.id
                  ? 'bg-emerald-600 text-white shadow-md shadow-emerald-900/20'
                  : 'text-slate-600 hover:bg-slate-100'
              }`}
            >
              {cat.label}
            </button>
          ))}
        </div>

        <div className="relative w-full md:w-72">
          <Search className="absolute left-3.5 top-1/2 -translate-y-1/2 h-4 w-4 text-[#526071]" />
          <input
            type="text"
            value={searchQuery}
            onChange={(e) => setSearchQuery(e.target.value)}
            placeholder="Tìm theo tên tour, mã tour..."
            className="w-full pl-10 pr-4 py-2 rounded-xl border border-slate-200 text-xs font-medium focus:border-emerald-500 focus:outline-none bg-slate-50"
          />
        </div>
      </div>

      {/* TOUR GRID LIST */}
      <div className="rounded-3xl border border-slate-200 bg-white p-6 shadow-sm space-y-4">
        <div className="flex items-center justify-between border-b border-slate-100 pb-4">
          <div>
            <h3 className="font-extrabold text-slate-900 text-base">
              {lifecycleFilter === 'ACTIVE'
                ? 'Tour Đang Mở Bán'
                : lifecycleFilter === 'PENDING_APPROVAL'
                  ? 'Tour Đang Chờ Admin Kiểm Duyệt'
                  : lifecycleFilter === 'REJECTED'
                    ? 'Tour Bị Admin Từ Chối (Cần Chỉnh Sửa)'
                    : lifecycleFilter === 'ARCHIVED'
                      ? 'Kho Lưu Trữ Tour Đã Kết Thúc'
                      : 'Danh Sách Tất Cả Tour'}{' '}
              ({filteredTours.length})
            </h3>
            <p className="text-xs text-slate-500">
              {lifecycleFilter === 'ACTIVE'
                ? 'Các tour đã được Admin duyệt và đang hiển thị cho khách hàng đặt mua trên hệ thống'
                : lifecycleFilter === 'PENDING_APPROVAL'
                  ? 'Các tour mới tạo hoặc vừa chỉnh sửa lại đang chờ Quản trị viên xét duyệt trước khi mở bán'
                  : lifecycleFilter === 'REJECTED'
                    ? 'Các tour chưa đạt yêu cầu kiểm duyệt — hãy xem lý do từ chối, chỉnh sửa và lưu lại để gửi duyệt lại'
                    : lifecycleFilter === 'ARCHIVED'
                      ? 'Lưu trữ tự động các tour đã qua ngày khởi hành để đối soát doanh thu'
                      : 'Toàn bộ tour thuộc đại lý của bạn ở mọi trạng thái kiểm duyệt'}
            </p>
          </div>
          <span className="text-xs font-bold text-slate-500">Đã lưu trực tiếp MySQL Database</span>
        </div>

        {loading ? (
          <div className="flex h-40 items-center justify-center">
            <div className="h-8 w-8 animate-spin rounded-full border-4 border-emerald-600 border-t-transparent"></div>
          </div>
        ) : filteredTours.length === 0 ? (
          <div className="text-center py-12 text-[#526071] space-y-2">
            <Compass className="h-10 w-10 text-[#475569] mx-auto" />
            <p className="text-xs font-medium">Chưa có tour nào phù hợp với bộ lọc hiện tại.</p>
          </div>
        ) : (
          <div className="grid grid-cols-1 md:grid-cols-2 lg:grid-cols-3 gap-6 pt-2">
            {filteredTours.map((t) => {
              const allSchedules = tourScheduleService.getSchedulesForTour(t.id);
              const hasUpcoming = tourScheduleService.hasUpcomingSchedule(t.id);
              const hasNoSchedules = allSchedules.length === 0;
              const isActiveApproved = t.status === TourStatus.ACTIVE || (t.status as any) === 'APPROVED';
              const nearestDate = tourScheduleService.getTourDepartureDateDisplay(t.id, t.category);
              const seats = tourScheduleService.getTourAvailableSeats(t.id);

              return (
                <div
                  key={t.id}
                  className="rounded-2xl border border-slate-200 bg-white overflow-hidden shadow-sm hover:shadow-md transition space-y-3 flex flex-col justify-between"
                >
                  <div>
                    <div className="relative h-44 overflow-hidden bg-slate-100">
                      <img src={t.thumbnailUrl} alt={t.title} className="w-full h-full object-cover" />
                      <span className="absolute top-3 left-3 bg-white backdrop-blur-md text-[#0F172A] text-[10px] font-mono font-bold px-2.5 py-1 rounded-lg">
                        {t.tourCode}
                      </span>
                      <span
                        className={`absolute top-3 right-3 text-white text-[10px] font-bold px-2.5 py-1 rounded-lg ${
                          t.status === TourStatus.REJECTED
                            ? 'bg-rose-600'
                            : t.status === TourStatus.PENDING_APPROVAL
                              ? 'bg-amber-500'
                              : hasUpcoming
                                ? 'bg-emerald-600'
                                : hasNoSchedules && isActiveApproved
                                  ? 'bg-amber-600'
                                  : 'bg-slate-700'
                        }`}
                      >
                        {t.status === TourStatus.REJECTED
                          ? 'Bị Từ Chối'
                          : t.status === TourStatus.PENDING_APPROVAL
                            ? 'Chờ Duyệt'
                            : hasUpcoming
                              ? 'Đang Mở Bán'
                              : hasNoSchedules && isActiveApproved
                                ? 'Chưa Có Lịch'
                                : 'Đã Kết Thúc'}
                      </span>
                    </div>

                    <div className="p-4 space-y-2.5">
                      <h4 className="font-black text-slate-900 text-sm line-clamp-2 leading-snug">{t.title}</h4>
                      {isActiveApproved && hasNoSchedules && (
                        <button
                          type="button"
                          onClick={() => navigate(`/vendor/schedules?tourId=${t.id}`)}
                          className="w-full text-left rounded-xl bg-amber-50 hover:bg-amber-100 border border-amber-300 p-2.5 text-[11px] font-bold text-amber-800 flex items-center justify-between gap-2 transition cursor-pointer"
                        >
                          <span className="flex items-center gap-1.5">
                            <CalendarDays className="h-3.5 w-3.5 shrink-0 text-amber-600" />
                            Chưa có lịch khởi hành — Thêm lịch ngay
                          </span>
                          <span className="text-amber-700 shrink-0">→</span>
                        </button>
                      )}
                      {t.status === TourStatus.PENDING_APPROVAL && (
                        <div className="rounded-xl bg-amber-50 border border-amber-200 p-2.5 text-[11px] text-amber-800 flex items-start gap-1.5">
                          <Clock className="h-3.5 w-3.5 shrink-0 mt-0.5 text-amber-600" />
                          <span>Đang chờ Quản trị viên xét duyệt. Tour chưa hiển thị công khai với khách hàng.</span>
                        </div>
                      )}
                      {t.status === TourStatus.REJECTED && (
                        <div className="rounded-xl bg-rose-50 border border-rose-200 p-2.5 text-[11px] text-rose-800 space-y-1">
                          <div className="font-extrabold flex items-center gap-1 text-rose-700">
                            <AlertTriangle className="h-3.5 w-3.5 shrink-0" />
                            Admin đã từ chối kiểm duyệt tour này
                          </div>
                          <p className="leading-relaxed">
                            <strong>Lý do:</strong> {t.rejectionReason || 'Nội dung hoặc hình ảnh chưa đạt yêu cầu. Vui lòng cập nhật và gửi duyệt lại.'}
                          </p>
                        </div>
                      )}
                      <p className="text-xs text-slate-500">
                        Khởi hành: <strong>{t.departureLocation}</strong> | Thời lượng: {t.durationDays}N{t.durationNights}Đ
                      </p>

                      {/* Live Departure & Seats Status Pill */}
                      <div className="p-2 rounded-xl bg-slate-50 border border-slate-200/80 text-[11px] space-y-1">
                        <div className="flex items-center justify-between text-slate-700 font-medium">
                          <span>📅 Đợt gần nhất:</span>
                          <strong className={hasUpcoming ? 'text-slate-900' : 'text-slate-400'}>{nearestDate}</strong>
                        </div>
                        <div className="flex items-center justify-between text-slate-700 font-medium">
                          <span>Số chỗ còn trống:</span>
                          <strong className={seats > 0 ? 'text-emerald-600' : 'text-rose-600'}>{seats} chỗ</strong>
                        </div>
                      </div>

                      <div className="pt-2 flex items-baseline justify-between border-t border-slate-100">
                        <span className="text-[11px] text-[#526071] font-medium">Giá người lớn:</span>
                        <span className="text-base font-black text-rose-600">{t.price.toLocaleString('vi-VN')} đ</span>
                      </div>
                    </div>
                  </div>

                  <div className="p-4 pt-0 grid grid-cols-2 sm:grid-cols-4 gap-2 border-t border-slate-100 mt-2">
                    <button
                      onClick={() => {
                        setSentimentTour({ id: t.id, title: t.title });
                        setShowSentimentModal(true);
                      }}
                      className="flex items-center justify-center gap-1 rounded-xl bg-cyan-50 text-cyan-700 py-2 text-[11px] font-bold hover:bg-cyan-100 transition border border-cyan-200/60"
                      title="Phân tích cảm xúc & ý kiến du khách đã đi tour này"
                    >
                      <Sparkles className="h-3.5 w-3.5 text-cyan-600" /> Cảm Xúc
                    </button>
                    <button
                      onClick={() => navigate(`/vendor/tours/${t.id}/edit`)}
                      className="flex items-center justify-center gap-1 rounded-xl bg-slate-100 text-slate-700 py-2 text-[11px] font-bold hover:bg-slate-200 transition"
                    >
                      <Edit className="h-3.5 w-3.5" /> Sửa
                    </button>
                    <button
                      onClick={() => navigate(`/vendor/schedules?tourId=${t.id}`)}
                      className="flex items-center justify-center gap-1 rounded-xl bg-sky-50 text-sky-700 py-2 text-[11px] font-bold hover:bg-sky-100 transition"
                    >
                      <CalendarDays className="h-3.5 w-3.5" /> Lịch Slot
                    </button>
                    <button
                      onClick={() => handleDeleteTour(t.id, t.title)}
                      className="flex items-center justify-center gap-1 rounded-xl bg-rose-50 text-rose-600 py-2 text-[11px] font-bold hover:bg-rose-100 transition"
                    >
                      <Trash2 className="h-3.5 w-3.5" /> Xóa
                    </button>
                  </div>
                </div>
              );
            })}
          </div>
        )}
      </div>

      {/* AI Sentiment Analysis Modal for Vendor */}
      <AdminSentimentModal
        isOpen={showSentimentModal}
        onClose={() => setShowSentimentModal(false)}
        tourId={sentimentTour?.id}
        tourTitle={sentimentTour?.title}
        role="VENDOR"
      />
    </div>
  );
};
