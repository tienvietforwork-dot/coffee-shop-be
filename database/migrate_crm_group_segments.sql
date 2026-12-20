-- Chỉ nhóm phân loại hệ thống là loại trừ lẫn nhau.
-- Các nhóm khách tự tạo (vd. "Thích Matcha") là nhãn bổ sung và được chồng lấp.
BEGIN;

DROP INDEX IF EXISTS public.uq_customer_group_members_one_active_group;

-- Bảo đảm một khách không bị thêm trùng vào cùng một nhóm đang hoạt động.
CREATE UNIQUE INDEX IF NOT EXISTS uq_customer_group_members
    ON public.customer_group_members (group_id, customer_id)
    WHERE del_flag = FALSE;

COMMIT;
