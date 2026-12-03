import axiosClient from './axiosClient';
import { ApiResponse } from '../types/common';

const MAX_UPLOAD_BYTES = 5 * 1024 * 1024; // 5MB

export const isLikelyWebPageUrl = (url: string): boolean => {
  const trimmed = (url || '').trim().toLowerCase();
  if (!trimmed || trimmed.startsWith('data:image/') || trimmed.startsWith('/')) return false;
  return /\.(htm|html|php|aspx?)(\?.*|#.*)?$/.test(trimmed);
};

const compressImageFile = (file: File, maxDim = 1280): Promise<File> =>
  new Promise((resolve) => {
    if (!file.type.startsWith('image/') || file.type === 'image/gif') {
      resolve(file);
      return;
    }
    const reader = new FileReader();
    reader.onerror = () => resolve(file);
    reader.onload = () => {
      const img = new Image();
      img.onerror = () => resolve(file);
      img.onload = () => {
        const scale = Math.min(1, maxDim / Math.max(img.width, img.height));
        const width = Math.max(1, Math.round(img.width * scale));
        const height = Math.max(1, Math.round(img.height * scale));
        const canvas = document.createElement('canvas');
        canvas.width = width;
        canvas.height = height;
        const ctx = canvas.getContext('2d');
        if (!ctx) {
          resolve(file);
          return;
        }
        ctx.fillStyle = '#FFFFFF';
        ctx.fillRect(0, 0, width, height);
        ctx.drawImage(img, 0, 0, width, height);
        canvas.toBlob(
          (blob) => {
            if (!blob || blob.size >= file.size) {
              resolve(file);
              return;
            }
            const baseName = file.name.replace(/\.[^.]+$/, '') || 'upload';
            resolve(new File([blob], `${baseName}.jpg`, { type: 'image/jpeg' }));
          },
          'image/jpeg',
          0.82
        );
      };
      img.src = String(reader.result);
    };
    reader.readAsDataURL(file);
  });

export const mediaService = {
  uploadImage: async (file: File, folder = 'smarttravel'): Promise<string> => {
    if (!file.type.startsWith('image/')) {
      throw new Error('Vui lòng chỉ chọn tệp hình ảnh (JPG, PNG, WEBP, GIF).');
    }
    if (file.size > MAX_UPLOAD_BYTES) {
      throw new Error('Dung lượng ảnh tối đa 5MB. Vui lòng chọn ảnh nhẹ hơn.');
    }

    const optimized = await compressImageFile(file);
    const formData = new FormData();
    formData.append('file', optimized);
    formData.append('folder', folder);

    const res: ApiResponse<{ url: string; storage: string }> = await axiosClient.post(
      '/media/upload',
      formData,
      { headers: { 'Content-Type': 'multipart/form-data' } }
    );

    if (!res?.data?.url) {
      throw new Error(res?.message || 'Không thể tải hình ảnh lên máy chủ.');
    }
    return res.data.url;
  },
};
