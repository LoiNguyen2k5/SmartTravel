import React, { useEffect, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import {
  Plus,
  Compass,
  ArrowLeft,
  Sparkles,
  Upload,
  Loader2,
  Trash2,
  Eye,
  Image as ImageIcon,
  CalendarDays,
  CheckCircle2,
  XCircle,
  X,
} from 'lucide-react';
import { tourService } from '../../services/tourService';
import { visaService } from '../../services/visaService';
import { destinationService, Destination } from '../../services/destinationService';
import { mediaService, isLikelyWebPageUrl } from '../../services/mediaService';
import { VisaTemplate } from '../../types/visa';
import { AiTourGeneratorModal } from '../../components/vendor/AiTourGeneratorModal';
import { TourAiGenerateResult } from '../../services/aiService';

interface DayPlan {
  day: number;
  title: string;
  details: string;
}

export const CreateTourPage: React.FC = () => {
  const navigate = useNavigate();
  const [showAiModal, setShowAiModal] = useState(false);
  const [showPreview, setShowPreview] = useState(false);

  const [title, setTitle] = useState('');
  const [tourCode, setTourCode] = useState('');
  const [price, setPrice] = useState<number>(0);
  const [childPrice, setChildPrice] = useState<number>(0);
  const [durationDays, setDurationDays] = useState<number>(3);
  const [durationNights, setDurationNights] = useState<number>(2);
  const [departureLocation, setDepartureLocation] = useState('TP.Hồ Chí Minh');
  const [remainingSeats, setRemainingSeats] = useState<number>(30);
  const [destinationId, setDestinationId] = useState<number | ''>('');
  const [destinations, setDestinations] = useState<Destination[]>([]);

  const [thumbnailUrl, setThumbnailUrl] = useState('');
  const [thumbPreviewErr, setThumbPreviewErr] = useState(false);
  const [uploadingThumb, setUploadingThumb] = useState(false);

  const [gallery, setGallery] = useState<string[]>([]);
  const [galleryInputUrl, setGalleryInputUrl] = useState('');
  const [uploadingGallery, setUploadingGallery] = useState(false);

  const [category, setCategory] = useState<'DOMESTIC' | 'NUOC_NGOAI'>('DOMESTIC');
  const [visaTemplates, setVisaTemplates] = useState<VisaTemplate[]>([]);
  const [selectedVisaTemplateId, setSelectedVisaTemplateId] = useState<number | null>(null);

  const [description, setDescription] = useState('');
  const [includedServices, setIncludedServices] = useState(
    '• Xe du lịch đời mới / Vé máy bay khứ hồi theo chương trình\n• Khách sạn tiêu chuẩn 3-4 sao (2 khách/phòng)\n• Các bữa ăn theo lịch trình, vé tham quan các điểm\n• Hướng dẫn viên chuyên nghiệp & Bảo hiểm du lịch trọn gói'
  );
  const [excludedServices, setExcludedServices] = useState(
    '• Chi phí cá nhân, giặt ủi, nước uống ngoài chương trình\n• Phụ thu phòng đơn (nếu đi lẻ 1 khách yêu cầu ở riêng)\n• Thuế VAT và phí dịch vụ Visa (nếu là tour quốc tế yêu cầu Visa)'
  );
  const [cancellationPolicy, setCancellationPolicy] = useState(
    '• Hủy trước 15 ngày: Miễn phí hoặc chỉ tính phí xuất vé máy bay/visa đã phát sinh\n• Hủy từ 7 - 14 ngày: Phí hủy 50% tổng giá trị đơn\n• Hủy trong vòng 7 ngày trước khởi hành: Không hoàn tiền'
  );
  const [dayPlans, setDayPlans] = useState<DayPlan[]>([
    { day: 1, title: 'Đón đoàn & Khởi hành khám phá điểm đến', details: '' },
    { day: 2, title: 'Tham quan các danh thắng nổi bật & Ẩm thực địa phương', details: '' },
    { day: 3, title: 'Mua sắm đặc sản & Tiễn đoàn kết thúc hành trình', details: '' },
  ]);

  const [loading, setLoading] = useState(false);
  const [error, setError] = useState('');

  useEffect(() => {
    destinationService
      .getAllDestinations()
      .then((res) => {
        if (res.data) setDestinations(res.data);
      })
      .catch(() => {});
  }, []);

  useEffect(() => {
    if (category === 'NUOC_NGOAI') {
      visaService
        .getTemplates(title)
        .then((list) => {
          setVisaTemplates(list);
          if (selectedVisaTemplateId === null && list.length > 0 && title.trim()) {
            const lower = title.toLowerCase();
            const matched = list.find((t) => lower.includes(t.country.toLowerCase()));
            if (matched) setSelectedVisaTemplateId(matched.id);
          }
        })
        .catch(() => {});
    } else {
      setSelectedVisaTemplateId(null);
    }
  }, [category, title]);

  const handleApplyAiContent = (aiData: TourAiGenerateResult) => {
    if (aiData.title) setTitle(aiData.title);
    if (aiData.tourCode) setTourCode(aiData.tourCode);
    if (aiData.suggestedPrice) setPrice(aiData.suggestedPrice);
    if (aiData.suggestedChildPrice) setChildPrice(aiData.suggestedChildPrice);
    if (aiData.description) setDescription(aiData.description);
    // P1-08: Áp dụng đủ toàn bộ 9 trường AI sinh ra (bao gồm dịch vụ, chính sách hủy và lịch trình từng ngày)
    if (aiData.includedServices) setIncludedServices(aiData.includedServices);
    if (aiData.excludedServices) setExcludedServices(aiData.excludedServices);
    if (aiData.cancellationPolicy) setCancellationPolicy(aiData.cancellationPolicy);
    if (aiData.itineraryDetails) {
      try {
        const parsed = JSON.parse(aiData.itineraryDetails);
        if (Array.isArray(parsed) && parsed.length > 0) {
          const mappedPlans: DayPlan[] = parsed.map((item: any, idx: number) => ({
            day: Number(item?.day) || idx + 1,
            title: String(item?.title || `Ngày ${idx + 1}`),
            details: String(item?.content || item?.details || item?.description || ''),
          }));
          setDayPlans(mappedPlans);
        }
      } catch {
        // Bỏ qua nếu itineraryDetails không phải JSON hợp lệ
      }
    }
  };

  const handleUploadThumbnail = async (e: React.ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0];
    e.target.value = '';
    if (!file) return;
    setError('');
    setUploadingThumb(true);
    setThumbPreviewErr(false);
    try {
      const url = await mediaService.uploadImage(file, 'tours');
      setThumbnailUrl(url);
    } catch (err: any) {
      setError(err?.response?.data?.message || err?.message || 'Không thể tải ảnh đại diện lên.');
    } finally {
      setUploadingThumb(false);
    }
  };

  const handleUploadGalleryFiles = async (e: React.ChangeEvent<HTMLInputElement>) => {
    const files = Array.from(e.target.files || []);
    e.target.value = '';
    if (files.length === 0) return;
    setError('');
    setUploadingGallery(true);
    try {
      const uploaded: string[] = [];
      for (const file of files) {
        const url = await mediaService.uploadImage(file, 'tours/gallery');
        uploaded.push(url);
      }
      setGallery((prev) => [...prev, ...uploaded]);
    } catch (err: any) {
      setError(err?.response?.data?.message || err?.message || 'Không thể tải ảnh thư viện lên.');
    } finally {
      setUploadingGallery(false);
    }
  };

  const handleAddGalleryUrl = () => {
    const trimmed = galleryInputUrl.trim();
    if (!trimmed) return;
    if (isLikelyWebPageUrl(trimmed)) {
      setError('Link vừa dán là trang báo/HTML (.htm/.html), không phải đường dẫn hình ảnh trực tiếp.');
      return;
    }
    setError('');
    setGallery((prev) => [...prev, trimmed]);
    setGalleryInputUrl('');
  };

  const handleAddDay = () => {
    setDayPlans((prev) => [...prev, { day: prev.length + 1, title: '', details: '' }]);
  };

  const handleRemoveDay = (idx: number) => {
    setDayPlans((prev) =>
      prev.filter((_, i) => i !== idx).map((d, i) => ({ ...d, day: i + 1 }))
    );
  };

  const serializeItinerary = (): string => {
    return dayPlans
      .filter((d) => d.title.trim() || d.details.trim())
      .map((d) => `Ngày ${d.day}: ${d.title.trim() || 'Lịch trình tham quan'}\n${d.details.trim()}`)
      .join('\n\n')
      .trim();
  };

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setError('');

    if (!title.trim() || price <= 0 || !thumbnailUrl.trim()) {
      setError('Vui lòng điền đầy đủ tên tour, giá tour hợp lệ và hình ảnh đại diện!');
      return;
    }
    if (isLikelyWebPageUrl(thumbnailUrl)) {
      setError('Ảnh đại diện đang là đường dẫn trang web (.htm/.html). Vui lòng tải ảnh từ máy hoặc dán link ảnh hợp lệ (.jpg/.png/.webp).');
      return;
    }

    setLoading(true);
    try {
      const generatedCode = tourCode.trim() || `TOUR-${Date.now().toString().slice(-6)}`;
      const itineraryText = serializeItinerary();
      const mergedGallery = gallery.length > 0 ? gallery : [thumbnailUrl.trim()];

      const res = await tourService.createTour({
        tourCode: generatedCode,
        title: title.trim(),
        description: description.trim(),
        price,
        childPrice: childPrice > 0 ? childPrice : Math.round(price * 0.7),
        durationDays,
        durationNights,
        departureLocation: departureLocation.trim(),
        destinationId: destinationId ? Number(destinationId) : undefined,
        thumbnailUrl: thumbnailUrl.trim(),
        gallery: mergedGallery,
        category: category as any,
        remainingSeats: Math.max(1, remainingSeats || 20),
        includedServices: includedServices.trim() || undefined,
        excludedServices: excludedServices.trim() || undefined,
        cancellationPolicy: cancellationPolicy.trim() || undefined,
        itineraryDetails: itineraryText || undefined,
        visaTemplateId: category === 'NUOC_NGOAI' ? selectedVisaTemplateId : null,
      });

      const isPendingApproval = res?.data?.status === 'PENDING_APPROVAL';
      if (isPendingApproval) {
        alert('Tạo Tour thành công! Tour đã được gửi cho Quản trị viên kiểm duyệt và sẽ tự động mở bán sau khi được phê duyệt.');
        navigate('/vendor/tours?tab=PENDING_APPROVAL');
      } else {
        alert('Tạo Tour du lịch mới thành công! Tour đã được lưu vào hệ thống.');
        navigate('/vendor/tours');
      }
    } catch (err: any) {
      setError(err?.response?.data?.message || err?.message || 'Không thể tạo tour. Vui lòng kiểm tra lại.');
    } finally {
      setLoading(false);
    }
  };

  return (
    <div className="mx-auto max-w-4xl px-2 sm:px-4 py-6 space-y-6">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="text-2xl sm:text-3xl font-extrabold text-slate-900 flex items-center gap-2">
            <Plus className="h-7 w-7 text-emerald-600" /> Tạo Tour Du Lịch Mới
          </h1>
          <p className="mt-1 text-sm text-slate-600">
            Nhập đầy đủ thông tin, thư viện ảnh, dịch vụ, lịch trình từng ngày và xem trước trước khi gửi Admin kiểm duyệt
          </p>
        </div>
        <div className="flex items-center gap-2">
          <button
            type="button"
            onClick={() => setShowPreview(true)}
            className="flex items-center gap-1.5 rounded-xl border border-emerald-300 bg-emerald-50 px-3.5 py-2 text-xs font-bold text-emerald-800 hover:bg-emerald-100 transition cursor-pointer"
          >
            <Eye className="h-4 w-4" /> Xem trước (Preview)
          </button>
          <button
            type="button"
            onClick={() => navigate('/vendor/tours')}
            className="flex items-center gap-1 rounded-xl border border-slate-200 bg-white px-3.5 py-2 text-xs font-bold text-slate-600 hover:text-slate-900 cursor-pointer"
          >
            <ArrowLeft className="h-4 w-4" /> Quay lại
          </button>
        </div>
      </div>

      {error && (
        <div className="rounded-xl bg-rose-50 p-3.5 text-xs font-semibold text-rose-700 border border-rose-200">
          {error}
        </div>
      )}

      {/* AI GENERATOR BANNER */}
      <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-4 rounded-3xl bg-gradient-to-r from-emerald-500/10 via-teal-500/10 to-indigo-500/10 border border-emerald-500/20 p-5 shadow-sm">
        <div className="flex items-center gap-3.5">
          <div className="flex h-11 w-11 shrink-0 items-center justify-center rounded-2xl bg-gradient-to-tr from-emerald-600 to-teal-500 text-white shadow-md shadow-emerald-600/20">
            <Sparkles className="h-5 w-5" />
          </div>
          <div>
            <h3 className="text-sm font-black text-slate-900 flex items-center gap-2">
              Trợ Lý AI Tạo Nội Dung Tour
              <span className="text-[10px] bg-emerald-100 text-emerald-800 font-extrabold px-2 py-0.5 rounded-full">
                Tự Động
              </span>
            </h3>
            <p className="text-xs text-slate-500 mt-0.5">
              Tự động viết mô tả hấp dẫn &amp; gợi ý giá bán chỉ với 1 click
            </p>
          </div>
        </div>
        <button
          type="button"
          onClick={() => setShowAiModal(true)}
          className="flex items-center justify-center gap-1.5 rounded-2xl bg-gradient-to-r from-emerald-600 to-teal-600 px-4 py-2.5 text-xs font-black text-white hover:from-emerald-500 hover:to-teal-500 transition shadow-md whitespace-nowrap cursor-pointer"
        >
          <Sparkles className="h-4 w-4 text-amber-300" /> Tạo bằng AI
        </button>
      </div>

      <AiTourGeneratorModal
        isOpen={showAiModal}
        onClose={() => setShowAiModal(false)}
        onApply={handleApplyAiContent}
      />

      <form onSubmit={handleSubmit} className="space-y-6">
        {/* SECTION 1: THÔNG TIN CƠ BẢN */}
        <div className="rounded-3xl border border-slate-200 bg-white p-6 shadow-sm space-y-4">
          <h2 className="text-base font-extrabold text-slate-900 border-b border-slate-100 pb-3">
            1. Thông Tin Cơ Bản, Điểm Đến &amp; Giá Bán
          </h2>

          <div>
            <label className="block text-xs font-bold text-slate-700 mb-1">Tên Tour *</label>
            <input
              type="text"
              required
              value={title}
              onChange={(e) => setTitle(e.target.value)}
              placeholder="VD: TOUR KHÁM PHÁ ĐÀ NẴNG - HỘI AN 3N2Đ"
              className="w-full rounded-xl border border-slate-300 px-4 py-2.5 text-sm focus:border-emerald-500 focus:outline-none"
            />
          </div>

          <div className="grid grid-cols-1 sm:grid-cols-3 gap-4">
            <div>
              <label className="block text-xs font-bold text-slate-700 mb-1">Mã Tour</label>
              <input
                type="text"
                value={tourCode}
                onChange={(e) => setTourCode(e.target.value.toUpperCase())}
                placeholder="VD: DN-HA-3N2D"
                className="w-full rounded-xl border border-slate-300 px-4 py-2.5 text-sm uppercase focus:outline-none"
              />
            </div>
            <div>
              <label className="block text-xs font-bold text-slate-700 mb-1">Phân loại Tour</label>
              <select
                value={category}
                onChange={(e) => setCategory(e.target.value as any)}
                className="w-full rounded-xl border border-slate-300 px-4 py-2.5 text-sm focus:outline-none bg-white font-medium"
              >
                <option value="DOMESTIC">Trong nước (Domestic)</option>
                <option value="NUOC_NGOAI">Nước ngoài (International)</option>
              </select>
            </div>
            <div>
              <label className="block text-xs font-bold text-slate-700 mb-1">Địa Danh / Điểm Đến</label>
              <select
                value={destinationId}
                onChange={(e) => setDestinationId(e.target.value ? Number(e.target.value) : '')}
                className="w-full rounded-xl border border-slate-300 px-4 py-2.5 text-sm focus:outline-none bg-white font-medium"
              >
                <option value="">-- Chọn địa danh --</option>
                {destinations.map((d) => (
                  <option key={d.id} value={d.id}>
                    {d.name} ({d.city}, {d.country})
                  </option>
                ))}
              </select>
            </div>
          </div>

          {category === 'NUOC_NGOAI' && (
            <div className="rounded-xl border border-sky-200 bg-sky-50/70 p-4 space-y-1.5">
              <label className="block text-xs font-bold text-slate-800">
                Mẫu Hồ Sơ Visa Quốc Gia (Bỏ trống nếu tour thuộc diện miễn Visa như Thái Lan, Singapore)
              </label>
              <select
                value={selectedVisaTemplateId ?? ''}
                onChange={(e) => setSelectedVisaTemplateId(e.target.value ? Number(e.target.value) : null)}
                className="w-full rounded-xl border border-sky-300 px-3 py-2 text-xs font-semibold bg-white focus:outline-none"
              >
                <option value="">-- Miễn Visa / Không yêu cầu hồ sơ --</option>
                {visaTemplates.map((t) => (
                  <option key={t.id} value={t.id}>
                    {t.flagEmoji} {t.country} — {t.processingDays} ngày ĐSQ + {t.bufferDays ?? 3} ngày sơ duyệt • Phí DV: {t.visaFee.toLocaleString('vi-VN')}đ
                  </option>
                ))}
              </select>
            </div>
          )}

          <div className="grid grid-cols-1 sm:grid-cols-3 gap-4">
            <div>
              <label className="block text-xs font-bold text-slate-700 mb-1">Giá người lớn (VNĐ) *</label>
              <input
                type="number"
                min="0"
                required
                value={price || ''}
                onChange={(e) => setPrice(Number(e.target.value))}
                placeholder="3500000"
                className="w-full rounded-xl border border-slate-300 px-4 py-2.5 text-sm font-bold text-rose-600 focus:outline-none"
              />
            </div>
            <div>
              <label className="block text-xs font-bold text-slate-700 mb-1">Giá trẻ em (VNĐ)</label>
              <input
                type="number"
                min="0"
                value={childPrice || ''}
                onChange={(e) => setChildPrice(Number(e.target.value))}
                placeholder="Mặc định 70% giá NL"
                className="w-full rounded-xl border border-slate-300 px-4 py-2.5 text-sm focus:outline-none"
              />
            </div>
            <div>
              <label className="block text-xs font-bold text-slate-700 mb-1">Số chỗ mở bán</label>
              <input
                type="number"
                min="1"
                max="300"
                value={remainingSeats}
                onChange={(e) => setRemainingSeats(Number(e.target.value))}
                className="w-full rounded-xl border border-slate-300 px-4 py-2.5 text-sm focus:outline-none"
              />
            </div>
          </div>

          <div className="grid grid-cols-1 sm:grid-cols-3 gap-4">
            <div>
              <label className="block text-xs font-bold text-slate-700 mb-1">Số ngày *</label>
              <input
                type="number"
                min="1"
                value={durationDays}
                onChange={(e) => setDurationDays(Number(e.target.value))}
                className="w-full rounded-xl border border-slate-300 px-4 py-2.5 text-sm focus:outline-none"
              />
            </div>
            <div>
              <label className="block text-xs font-bold text-slate-700 mb-1">Số đêm *</label>
              <input
                type="number"
                min="0"
                value={durationNights}
                onChange={(e) => setDurationNights(Number(e.target.value))}
                className="w-full rounded-xl border border-slate-300 px-4 py-2.5 text-sm focus:outline-none"
              />
            </div>
            <div>
              <label className="block text-xs font-bold text-slate-700 mb-1">Điểm khởi hành *</label>
              <input
                type="text"
                required
                value={departureLocation}
                onChange={(e) => setDepartureLocation(e.target.value)}
                placeholder="TP.Hồ Chí Minh"
                className="w-full rounded-xl border border-slate-300 px-4 py-2.5 text-sm focus:outline-none"
              />
            </div>
          </div>
        </div>

        {/* SECTION 2: HÌNH ẢNH & GALLERY */}
        <div className="rounded-3xl border border-slate-200 bg-white p-6 shadow-sm space-y-5">
          <h2 className="text-base font-extrabold text-slate-900 border-b border-slate-100 pb-3 flex items-center gap-2">
            <ImageIcon className="h-5 w-5 text-emerald-600" /> 2. Ảnh Đại Diện &amp; Thư Viện Ảnh (Tải trực tiếp hoặc URL)
          </h2>

          <div className="space-y-2">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <label className="text-xs font-bold text-slate-700">Ảnh Đại Diện (Thumbnail) *</label>
              <label className="inline-flex items-center gap-1.5 rounded-xl bg-emerald-50 border border-emerald-200 px-3 py-1.5 text-xs font-bold text-emerald-700 hover:bg-emerald-100 transition cursor-pointer">
                {uploadingThumb ? <Loader2 className="h-3.5 w-3.5 animate-spin" /> : <Upload className="h-3.5 w-3.5" />}
                <span>{uploadingThumb ? 'Đang tải ảnh...' : 'Tải ảnh từ máy'}</span>
                <input
                  type="file"
                  accept="image/png,image/jpeg,image/webp,image/gif"
                  onChange={handleUploadThumbnail}
                  disabled={uploadingThumb}
                  className="hidden"
                />
              </label>
            </div>
            <input
              type="text"
              required
              value={thumbnailUrl}
              onChange={(e) => {
                setThumbPreviewErr(false);
                setThumbnailUrl(e.target.value);
              }}
              placeholder="Dán link ảnh (.jpg/.png/.webp) hoặc bấm 'Tải ảnh từ máy'"
              className="w-full rounded-xl border border-slate-300 px-4 py-2.5 text-xs font-mono focus:border-emerald-500 focus:outline-none"
            />
            {thumbnailUrl && isLikelyWebPageUrl(thumbnailUrl) && (
              <p className="text-xs font-semibold text-rose-600">
                Link vừa nhập là trang web (.htm/.html), không phải hình ảnh. Vui lòng chọn ảnh từ máy hoặc dán link ảnh trực tiếp.
              </p>
            )}
            {thumbnailUrl && !isLikelyWebPageUrl(thumbnailUrl) && (
              <div className="rounded-2xl overflow-hidden border border-slate-200 h-44 bg-slate-50">
                {thumbPreviewErr ? (
                  <div className="h-full flex items-center justify-center text-xs font-semibold text-rose-600 px-4 text-center">
                    Không thể tải xem trước ảnh từ URL này. Vui lòng kiểm tra lại hoặc tải ảnh từ máy!
                  </div>
                ) : (
                  <img
                    src={thumbnailUrl}
                    alt="Xem trước ảnh đại diện"
                    onError={() => setThumbPreviewErr(true)}
                    className="h-full w-full object-cover"
                  />
                )}
              </div>
            )}
          </div>

          <div className="space-y-3 pt-2 border-t border-slate-100">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <label className="text-xs font-bold text-slate-700">
                Thư Viện Ảnh Chi Tiết ({gallery.length} ảnh)
              </label>
              <label className="inline-flex items-center gap-1.5 rounded-xl bg-sky-50 border border-sky-200 px-3 py-1.5 text-xs font-bold text-sky-700 hover:bg-sky-100 transition cursor-pointer">
                {uploadingGallery ? <Loader2 className="h-3.5 w-3.5 animate-spin" /> : <Upload className="h-3.5 w-3.5" />}
                <span>{uploadingGallery ? 'Đang tải...' : 'Tải nhiều ảnh từ máy'}</span>
                <input
                  type="file"
                  multiple
                  accept="image/png,image/jpeg,image/webp,image/gif"
                  onChange={handleUploadGalleryFiles}
                  disabled={uploadingGallery}
                  className="hidden"
                />
              </label>
            </div>

            {gallery.length > 0 && (
              <div className="grid grid-cols-2 sm:grid-cols-4 gap-3">
                {gallery.map((imgUrl, idx) => (
                  <div key={idx} className="relative group h-24 rounded-xl overflow-hidden border border-slate-200 bg-slate-100">
                    <img src={imgUrl} alt={`Gallery ${idx + 1}`} className="w-full h-full object-cover" />
                    <button
                      type="button"
                      onClick={() => setGallery((prev) => prev.filter((_, i) => i !== idx))}
                      className="absolute top-1.5 right-1.5 p-1 rounded-full bg-rose-600 text-white shadow cursor-pointer"
                      title="Xóa ảnh"
                    >
                      <Trash2 className="h-3.5 w-3.5" />
                    </button>
                  </div>
                ))}
              </div>
            )}

            <div className="flex gap-2">
              <input
                type="text"
                value={galleryInputUrl}
                onChange={(e) => setGalleryInputUrl(e.target.value)}
                placeholder="Hoặc dán URL ảnh bổ sung rồi bấm Thêm ảnh..."
                className="flex-1 rounded-xl border border-slate-300 px-4 py-2 text-xs focus:border-emerald-500 focus:outline-none"
              />
              <button
                type="button"
                onClick={handleAddGalleryUrl}
                className="rounded-xl bg-[#0B3B49] px-4 py-2 text-xs font-bold text-white hover:bg-[#0F5264] transition cursor-pointer"
              >
                + Thêm URL
              </button>
            </div>
          </div>
        </div>

        {/* SECTION 3: MÔ TẢ, DỊCH VỤ & CHÍNH SÁCH */}
        <div className="rounded-3xl border border-slate-200 bg-white p-6 shadow-sm space-y-4">
          <h2 className="text-base font-extrabold text-slate-900 border-b border-slate-100 pb-3">
            3. Mô Tả Hành Trình, Dịch Vụ &amp; Chính Sách Hủy
          </h2>

          <div>
            <label className="block text-xs font-bold text-slate-700 mb-1">Mô tả tổng quan</label>
            <textarea
              rows={4}
              value={description}
              onChange={(e) => setDescription(e.target.value)}
              placeholder="Mô tả chi tiết điểm nổi bật của hành trình du lịch..."
              className="w-full rounded-xl border border-slate-300 px-4 py-2.5 text-sm focus:border-emerald-500 focus:outline-none"
            />
          </div>

          <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
            <div>
              <label className="block text-xs font-bold text-emerald-700 mb-1">Dịch vụ bao gồm</label>
              <textarea
                rows={4}
                value={includedServices}
                onChange={(e) => setIncludedServices(e.target.value)}
                className="w-full rounded-xl border border-emerald-200 bg-emerald-50/30 px-3.5 py-2.5 text-xs leading-relaxed focus:border-emerald-500 focus:outline-none"
              />
            </div>
            <div>
              <label className="block text-xs font-bold text-rose-700 mb-1">Dịch vụ không bao gồm</label>
              <textarea
                rows={4}
                value={excludedServices}
                onChange={(e) => setExcludedServices(e.target.value)}
                className="w-full rounded-xl border border-rose-200 bg-rose-50/30 px-3.5 py-2.5 text-xs leading-relaxed focus:border-rose-500 focus:outline-none"
              />
            </div>
          </div>

          <div>
            <label className="block text-xs font-bold text-slate-700 mb-1">Chính sách hủy &amp; hoàn tiền</label>
            <textarea
              rows={3}
              value={cancellationPolicy}
              onChange={(e) => setCancellationPolicy(e.target.value)}
              className="w-full rounded-xl border border-slate-300 px-3.5 py-2.5 text-xs leading-relaxed focus:border-emerald-500 focus:outline-none"
            />
          </div>
        </div>

        {/* SECTION 4: LỊCH TRÌNH TỪNG NGÀY */}
        <div className="rounded-3xl border border-slate-200 bg-white p-6 shadow-sm space-y-4">
          <div className="flex items-center justify-between border-b border-slate-100 pb-3">
            <h2 className="text-base font-extrabold text-slate-900 flex items-center gap-2">
              <CalendarDays className="h-5 w-5 text-emerald-600" /> 4. Lịch Trình Chi Tiết Từng Ngày
            </h2>
            <button
              type="button"
              onClick={handleAddDay}
              className="inline-flex items-center gap-1 rounded-xl bg-emerald-50 border border-emerald-200 px-3 py-1.5 text-xs font-bold text-emerald-700 hover:bg-emerald-100 transition cursor-pointer"
            >
              <Plus className="h-3.5 w-3.5" /> Thêm ngày
            </button>
          </div>

          <div className="space-y-3">
            {dayPlans.map((plan, idx) => (
              <div key={idx} className="rounded-2xl border border-slate-200 bg-slate-50/70 p-4 space-y-2.5">
                <div className="flex items-center justify-between gap-2">
                  <span className="text-xs font-black text-[#0B3B49] uppercase">Ngày {plan.day}</span>
                  {dayPlans.length > 1 && (
                    <button
                      type="button"
                      onClick={() => handleRemoveDay(idx)}
                      className="text-xs font-bold text-rose-600 hover:underline cursor-pointer"
                    >
                      Xóa ngày
                    </button>
                  )}
                </div>
                <input
                  type="text"
                  value={plan.title}
                  onChange={(e) =>
                    setDayPlans((prev) =>
                      prev.map((d, i) => (i === idx ? { ...d, title: e.target.value } : d))
                    )
                  }
                  placeholder={`Tiêu đề Ngày ${plan.day} (VD: Đón khách - Tham quan Bà Nà Hills)`}
                  className="w-full rounded-xl border border-slate-300 bg-white px-3.5 py-2 text-xs font-bold focus:border-emerald-500 focus:outline-none"
                />
                <textarea
                  rows={2}
                  value={plan.details}
                  onChange={(e) =>
                    setDayPlans((prev) =>
                      prev.map((d, i) => (i === idx ? { ...d, details: e.target.value } : d))
                    )
                  }
                  placeholder="Sáng / Trưa / Chiều / Tối tham quan và ăn uống ở đâu..."
                  className="w-full rounded-xl border border-slate-300 bg-white px-3.5 py-2 text-xs focus:border-emerald-500 focus:outline-none"
                />
              </div>
            ))}
          </div>
        </div>

        {/* ACTION BAR */}
        <div className="flex flex-col sm:flex-row gap-3">
          <button
            type="button"
            onClick={() => setShowPreview(true)}
            className="sm:w-1/3 flex items-center justify-center gap-2 rounded-2xl border border-emerald-300 bg-white py-3.5 text-sm font-bold text-emerald-800 hover:bg-emerald-50 transition cursor-pointer"
          >
            <Eye className="h-4 w-4" /> Xem trước trang Tour
          </button>
          <button
            type="submit"
            disabled={loading || uploadingThumb || uploadingGallery}
            className="sm:w-2/3 flex items-center justify-center gap-2 rounded-2xl bg-emerald-600 py-3.5 text-sm font-bold text-white hover:bg-emerald-500 transition shadow-lg disabled:opacity-50 cursor-pointer"
          >
            <Compass className="h-4 w-4" /> {loading ? 'Đang gửi duyệt...' : 'Gửi Admin Kiểm Duyệt & Lưu Tour'}
          </button>
        </div>
      </form>

      {/* PREVIEW MODAL */}
      {showPreview && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-slate-950/70 backdrop-blur-sm p-3 sm:p-6">
          <div className="bg-white rounded-3xl max-w-3xl w-full max-h-[90dvh] overflow-y-auto shadow-2xl border border-slate-200">
            <div className="sticky top-0 z-10 flex items-center justify-between px-6 py-4 bg-white border-b border-slate-100">
              <div className="flex items-center gap-2 font-black text-slate-900">
                <Eye className="h-5 w-5 text-emerald-600" /> Bản Xem Trước Hiển Thị Cho Khách Hàng
              </div>
              <button
                type="button"
                onClick={() => setShowPreview(false)}
                className="p-1.5 rounded-xl hover:bg-slate-100 text-slate-500 cursor-pointer"
              >
                <X className="h-5 w-5" />
              </button>
            </div>
            <div className="p-6 space-y-5 text-xs">
              {thumbnailUrl && !isLikelyWebPageUrl(thumbnailUrl) && (
                <img
                  src={thumbnailUrl}
                  alt={title || 'Tour preview'}
                  className="w-full h-56 rounded-2xl object-cover border border-slate-200"
                />
              )}
              <div>
                <span className="inline-block px-2.5 py-0.5 rounded-full bg-emerald-50 text-emerald-700 font-bold text-[11px] border border-emerald-200">
                  {category === 'NUOC_NGOAI' ? 'Tour Nước Ngoài' : 'Tour Trong Nước'} • {durationDays}N{durationNights}Đ
                </span>
                <h3 className="text-xl font-black text-slate-900 mt-2">
                  {title || '(Chưa nhập tên tour)'}
                </h3>
                <div className="mt-2 flex flex-wrap gap-4 text-slate-600">
                  <span>Khởi hành: <strong>{departureLocation}</strong></span>
                  <span>Giá người lớn: <strong className="text-rose-600 text-sm">{(price || 0).toLocaleString('vi-VN')} đ</strong></span>
                  <span>Giá trẻ em: <strong>{(childPrice > 0 ? childPrice : Math.round((price || 0) * 0.7)).toLocaleString('vi-VN')} đ</strong></span>
                  <span>Số chỗ mở bán: <strong>{remainingSeats}</strong></span>
                </div>
              </div>

              {description && (
                <div className="rounded-2xl bg-slate-50 p-4 border border-slate-200 whitespace-pre-line text-slate-700 leading-relaxed">
                  {description}
                </div>
              )}

              {serializeItinerary() && (
                <div className="space-y-2">
                  <h4 className="font-extrabold text-slate-900 text-sm">Lịch trình chi tiết</h4>
                  <div className="rounded-2xl bg-slate-50 p-4 border border-slate-200 whitespace-pre-line text-slate-700 leading-relaxed">
                    {serializeItinerary()}
                  </div>
                </div>
              )}

              <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
                <div className="rounded-2xl bg-emerald-50/70 p-4 border border-emerald-200">
                  <div className="font-bold text-emerald-800 flex items-center gap-1.5 mb-1.5">
                    <CheckCircle2 className="h-4 w-4" /> Dịch vụ bao gồm
                  </div>
                  <p className="whitespace-pre-line text-slate-700 leading-relaxed">{includedServices}</p>
                </div>
                <div className="rounded-2xl bg-rose-50/70 p-4 border border-rose-200">
                  <div className="font-bold text-rose-800 flex items-center gap-1.5 mb-1.5">
                    <XCircle className="h-4 w-4" /> Không bao gồm
                  </div>
                  <p className="whitespace-pre-line text-slate-700 leading-relaxed">{excludedServices}</p>
                </div>
              </div>
            </div>
          </div>
        </div>
      )}
    </div>
  );
};
