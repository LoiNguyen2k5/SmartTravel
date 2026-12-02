import React from 'react';
import { Globe, ShieldCheck, Info, AlertTriangle } from 'lucide-react';

interface Props {
  hasVisaConfig: boolean;
  isOptedIn: boolean;
  onToggleOptIn: (val: boolean) => void;
  selfVisaCommitted?: boolean;
  onToggleSelfVisaCommitted?: (val: boolean) => void;
  selfVisaError?: boolean;
  visaFeePerPerson?: number;
  consularFeePerPerson?: number;
  totalGuests?: number;
  visaDeadlineText?: string | null;
}

const fmt = (n: number) =>
  new Intl.NumberFormat('vi-VN', { style: 'currency', currency: 'VND' }).format(n);

export const CheckoutVisaAddon: React.FC<Props> = ({
  hasVisaConfig,
  isOptedIn,
  onToggleOptIn,
  selfVisaCommitted = false,
  onToggleSelfVisaCommitted,
  selfVisaError = false,
  visaFeePerPerson = 0,
  consularFeePerPerson = 0,
  totalGuests = 1,
  visaDeadlineText,
}) => {
  if (!hasVisaConfig) return null;

  const totalServiceFee = visaFeePerPerson * totalGuests;

  return (
    <div
      className={`rounded-2xl border p-5 transition-all space-y-4 ${
        isOptedIn
          ? 'border-sky-500/60 bg-sky-500/10 shadow-[0_0_20px_rgba(14,165,233,0.12)]'
          : selfVisaError
          ? 'border-rose-400 bg-rose-50/40 shadow-[0_0_16px_rgba(244,63,94,0.12)]'
          : 'border-[#E6E1DA] bg-white hover:border-[#CBD5E1]'
      }`}
    >
      <label className="flex items-start gap-4 cursor-pointer">
        <div className="pt-1">
          <input
            type="checkbox"
            checked={isOptedIn}
            onChange={(e) => onToggleOptIn(e.target.checked)}
            className="w-5 h-5 accent-sky-500 rounded border-slate-600 cursor-pointer"
          />
        </div>
        <div className="flex-1 space-y-2">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <div className="flex items-center gap-2">
              <Globe className="text-[#0D9488] h-5 w-5" />
              <span className="font-bold text-[#0F172A] text-sm">
                Ủy quyền Đại lý hỗ trợ làm thủ tục Visa trọn gói
              </span>
            </div>
            {visaFeePerPerson > 0 && (
              <span className="text-xs font-extrabold text-[#0B3B49] bg-sky-500/15 border border-sky-500/30 px-2.5 py-1 rounded-full">
                +{fmt(visaFeePerPerson)} / khách ({fmt(totalServiceFee)} cho {totalGuests} khách)
              </span>
            )}
          </div>

          <p className="text-xs text-[#475569] leading-relaxed">
            Chuyên viên Visa của Đại lý sẽ <strong>sơ duyệt bản mềm trực tuyến</strong>, hướng dẫn hoàn thiện hồ sơ và{' '}
            <strong>đại diện đoàn nộp trực tiếp tại Đại sứ quán / Trung tâm thị thực</strong>. Nếu bạn đã có sẵn Visa còn hạn hoặc muốn tự túc, hãy bỏ chọn mục này và xác nhận cam kết bên dưới.
          </p>

          {isOptedIn && (
            <div className="flex flex-wrap items-center gap-x-5 gap-y-1.5 pt-1 text-[11px] text-[#526071]">
              {consularFeePerPerson > 0 && (
                <span className="inline-flex items-center gap-1.5">
                  <Info className="h-3.5 w-3.5 text-amber-700 shrink-0" />
                  Lệ phí Lãnh sự tham khảo: <strong className="text-amber-800">{fmt(consularFeePerPerson)}/khách</strong> (tách riêng theo quy định ĐSQ, không gộp vào phí dịch vụ)
                </span>
              )}
              {visaDeadlineText && (
                <span className="inline-flex items-center gap-1.5 text-[#0D9488] font-semibold">
                  <ShieldCheck className="h-3.5 w-3.5 shrink-0" />
                  Hạn chót nộp bản mềm cho Đại lý: {visaDeadlineText}
                </span>
              )}
            </div>
          )}
        </div>
      </label>

      {!isOptedIn && (
        <div
          className={`rounded-xl border p-3.5 transition-all ${
            selfVisaError
              ? 'border-rose-400 bg-rose-50'
              : 'border-amber-300 bg-amber-50/80'
          }`}
        >
          <label className="flex items-start gap-3 cursor-pointer">
            <input
              type="checkbox"
              checked={selfVisaCommitted}
              onChange={(e) => onToggleSelfVisaCommitted?.(e.target.checked)}
              className="mt-0.5 w-4 h-4 accent-amber-600 rounded cursor-pointer shrink-0"
            />
            <div className="space-y-1">
              <div className="flex items-center gap-1.5 text-xs font-extrabold text-amber-900">
                <AlertTriangle className="h-4 w-4 text-amber-700 shrink-0" />
                <span>Cam kết tự túc Visa (Bắt buộc khi không ủy quyền Đại lý) *</span>
              </div>
              <p className="text-[11px] text-amber-900/90 leading-relaxed">
                Tôi xác nhận đã có Visa còn hạn hợp lệ hoặc <strong>cam kết tự túc hoàn thiện thủ tục Visa trước ngày khởi hành</strong>. Tôi hiểu rằng đơn hàng này không bao gồm dịch vụ nộp hồ sơ Visa qua Đại lý và tự chịu trách nhiệm nếu không đủ điều kiện xuất nhập cảnh.
              </p>
              {selfVisaError && (
                <p className="text-[11px] font-bold text-rose-700 pt-0.5">
                  Vui lòng tích chọn cam kết tự túc Visa trước khi tiếp tục đặt tour.
                </p>
              )}
            </div>
          </label>
        </div>
      )}
    </div>
  );
};
