/**
 * Chuẩn hóa UX & Validate form phía client (v4.1).
 * Tự động kích hoạt cho mọi form có thuộc tính data-validate:
 * - Kiểm tra bắt buộc, độ dài, định dạng regex, khớp mật khẩu, khoảng số min/max, đối chiếu chéo data-gte (VD: Đến tuần >= Từ tuần)
 * - Tự động bổ sung nút Hiện/Ẩn mật khẩu cho ô password chưa có nút riêng
 * - Tự động hiển thị thanh đo độ mạnh mật khẩu cho ô autocomplete="new-password" chưa có box riêng
 * - Tự động hiển thị bộ đếm ký tự cho textarea có maxlength hoặc input có data-counter="true"
 * - Tự động trim khoảng trắng thừa ở đầu/cuối khi rời khỏi ô nhập text/email
 * - Ngăn bấm gửi lặp nhiều lần (double-submit) và cuộn mượt tới trường lỗi đầu tiên
 */
(function () {
    'use strict';

    var DEFAULT_REQUIRED = 'Vui lòng điền thông tin này.';

    function getFields(form) {
        return Array.prototype.slice.call(form.querySelectorAll('input, select, textarea'))
            .filter(function (f) {
                return f.type !== 'hidden' && f.type !== 'submit' && f.type !== 'button' && !f.disabled && !f.readOnly;
            });
    }

    function errorBox(field) {
        var id = (field.id || field.name) + '-error';
        var box = document.getElementById(id);
        if (!box) {
            box = document.createElement('p');
            box.id = id;
            box.className = 'field-error';
            box.setAttribute('role', 'alert');
            box.hidden = true;
            var group = field.closest('.form-group') || field.closest('.rl-field') || field.parentNode;
            group.appendChild(box);
        }
        return box;
    }

    /** Trả về thông báo lỗi, hoặc chuỗi rỗng nếu hợp lệ. */
    function check(form, field) {
        var d = field.dataset;

        if (field.type === 'file') {
            if (field.required && (!field.files || field.files.length === 0)) {
                return d.msgRequired || DEFAULT_REQUIRED;
            }
            if (field.files && field.files[0]) {
                var f = field.files[0];
                var maxMb = Number(d.maxSizeMb) || 25;
                var maxBytes = maxMb * 1024 * 1024;
                if (f.size > maxBytes) {
                    var actualMb = (f.size / (1024 * 1024)).toFixed(1).replace('.', ',');
                    return d.msgMaxSize || ('Tệp quá lớn (' + actualMb + ' MB). Giới hạn tối đa cho phép là ' + maxMb + ' MB.');
                }
                if (field.accept) {
                    var allowedExts = field.accept.split(',').map(function (s) {
                        return s.trim().toLowerCase().replace(/^\./, '');
                    });
                    var ext = (f.name.split('.').pop() || '').toLowerCase();
                    if (allowedExts.indexOf(ext) === -1) {
                        return 'Định dạng .' + ext + ' không được hỗ trợ. Vui lòng chọn tệp đúng định dạng (' + field.accept + ').';
                    }
                }
            }
            return '';
        }

        var isPassword = field.type === 'password' || d.origType === 'password';
        var val = isPassword ? field.value : String(field.value || '').trim();

        if (field.type === 'checkbox') {
            if (field.required && !field.checked) return d.msgRequired || DEFAULT_REQUIRED;
            return '';
        }
        if (field.required && val === '') return d.msgRequired || DEFAULT_REQUIRED;
        if (val === '') return '';

        if (field.type === 'number') {
            var num = Number(val);
            if (isNaN(num)) {
                return d.msgNumber || 'Vui lòng nhập một số hợp lệ.';
            }
            if (field.min !== '' && num < Number(field.min)) {
                return d.msgMin || ('Giá trị phải lớn hơn hoặc bằng ' + field.min + '.');
            }
            if (field.max !== '' && num > Number(field.max)) {
                return d.msgMax || ('Giá trị không được lớn hơn ' + field.max + '.');
            }
            if (d.gte) {
                var minTarget = document.getElementById(d.gte) || form.elements[d.gte];
                if (minTarget && String(minTarget.value || '').trim() !== '') {
                    var minTargetNum = Number(minTarget.value);
                    if (!isNaN(minTargetNum) && num < minTargetNum) {
                        return d.msgGte || ('Giá trị phải lớn hơn hoặc bằng ' + minTargetNum + '.');
                    }
                }
            }
        }

        if (d.minlength && val.length < Number(d.minlength)) {
            return d.msgMinlength || ('Cần ít nhất ' + d.minlength + ' ký tự.');
        }
        if (d.maxlength && val.length > Number(d.maxlength)) {
            return d.msgMaxlength || ('Không quá ' + d.maxlength + ' ký tự.');
        }
        if (d.pattern) {
            var re;
            try { re = new RegExp(d.pattern, 'u'); } catch (e) { re = null; }
            if (re && !re.test(val)) return d.msgPattern || 'Giá trị không hợp lệ.';
        }
        if (d.match) {
            var other = form.elements[d.match] || document.getElementById(d.match);
            if (other && other.value !== field.value) return d.msgMatch || 'Giá trị không khớp.';
        }
        return '';
    }

    function show(field, msg, isTouched) {
        var box = errorBox(field);
        var group = field.closest('.form-group') || field.closest('.rl-field') || field.parentNode;
        var hasValue = field.type === 'checkbox'
            ? field.checked
            : (field.type === 'file' ? (field.files && field.files.length > 0) : String(field.value || '').trim() !== '');

        if (msg) {
            box.textContent = msg;
            box.hidden = false;
            box.style.display = '';
            field.setAttribute('aria-invalid', 'true');
            if (group) {
                group.classList.add('has-error');
                group.classList.remove('is-valid');
            }
        } else {
            box.textContent = '';
            box.hidden = true;
            field.setAttribute('aria-invalid', 'false');
            if (group) {
                group.classList.remove('has-error');
                if (isTouched && hasValue && field.type !== 'checkbox') {
                    group.classList.add('is-valid');
                } else {
                    group.classList.remove('is-valid');
                }
            }
        }
    }

    /** Tự động gắn nút Hiện/Ẩn mật khẩu thống nhất cho mọi ô password chưa có nút riêng */
    function enhancePasswordToggle(field) {
        if (field.type !== 'password') return;
        if (field.dataset.noToggle === 'true') return;
        var parent = field.parentNode;
        if (!parent || parent.classList.contains('auth-pw-wrap') || parent.classList.contains('pro-pw-wrap')
                || parent.classList.contains('tc-input-wrapper')) {
            return;
        }

        field.dataset.origType = 'password';
        var wrap = document.createElement('div');
        wrap.className = 'pro-pw-wrap';
        parent.insertBefore(wrap, field);
        wrap.appendChild(field);

        var btn = document.createElement('button');
        btn.type = 'button';
        btn.className = 'pro-pw-btn';
        btn.setAttribute('aria-label', 'Hiện hoặc ẩn mật khẩu');
        btn.setAttribute('title', 'Hiện/ẩn mật khẩu');
        btn.innerHTML = '<svg width="17" height="17" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M1 12s4-8 11-8 11 8 11 8-4 8-11 8-11-8-11-8z"></path><circle cx="12" cy="12" r="3"></circle></svg>';
        wrap.appendChild(btn);

        btn.addEventListener('click', function () {
            var showPw = field.type === 'password';
            field.type = showPw ? 'text' : 'password';
            btn.classList.toggle('is-shown', showPw);
        });
    }

    /** Tự động gắn thanh đo độ mạnh mật khẩu cho ô tạo mật khẩu mới (nếu trang chưa tự có) */
    function enhancePasswordStrength(field) {
        var isNewPw = field.getAttribute('autocomplete') === 'new-password'
                && !field.dataset.match
                && field.dataset.noStrength !== 'true';
        if (!isNewPw) return;
        var group = field.closest('.form-group');
        if (!group || group.querySelector('.tc-pwd-rules-box') || group.querySelector('.pro-pw-meter-box')) return;

        var box = document.createElement('div');
        box.className = 'pro-pw-meter-box';
        box.innerHTML =
            '<div class="pro-pw-meter-top"><span>Độ mạnh mật khẩu</span><span data-pw-label>Chưa nhập</span></div>' +
            '<div class="pro-pw-track"><div class="pro-pw-fill" data-pw-bar></div></div>' +
            '<div class="pro-pw-checks">' +
                '<span class="pro-pw-check" data-rule="len">○ Từ 8 ký tự</span>' +
                '<span class="pro-pw-check" data-rule="letter">○ Có chữ cái</span>' +
                '<span class="pro-pw-check" data-rule="digit">○ Có chữ số</span>' +
                '<span class="pro-pw-check" data-rule="strong">○ Chữ hoa / ký tự đặc biệt</span>' +
            '</div>';

        var errEl = group.querySelector('.field-error');
        if (errEl) {
            group.insertBefore(box, errEl);
        } else {
            group.appendChild(box);
        }

        var bar = box.querySelector('[data-pw-bar]');
        var lbl = box.querySelector('[data-pw-label]');
        var rLen = box.querySelector('[data-rule="len"]');
        var rLet = box.querySelector('[data-rule="letter"]');
        var rDig = box.querySelector('[data-rule="digit"]');
        var rStr = box.querySelector('[data-rule="strong"]');

        function setRule(el, ok, text) {
            el.classList.toggle('pass', ok);
            el.textContent = (ok ? '✓ ' : '○ ') + text;
        }

        function update() {
            var v = field.value || '';
            var okLen = v.length >= 8;
            var okLet = /[A-Za-z]/.test(v);
            var okDig = /\d/.test(v);
            var okStr = /[A-Z]/.test(v) && /[^A-Za-z0-9]/.test(v);

            setRule(rLen, okLen, 'Từ 8 ký tự');
            setRule(rLet, okLet, 'Có chữ cái');
            setRule(rDig, okDig, 'Có chữ số');
            setRule(rStr, okStr, 'Chữ hoa / ký tự đặc biệt');

            var score = (okLen ? 1 : 0) + (okLet ? 1 : 0) + (okDig ? 1 : 0) + (okStr ? 1 : 0);
            if (!v.length) {
                bar.style.width = '0%';
                bar.style.background = '#cbd5e1';
                lbl.textContent = 'Chưa nhập';
                lbl.style.color = '#64748b';
            } else if (score <= 1) {
                bar.style.width = '25%';
                bar.style.background = '#ef4444';
                lbl.textContent = 'Yếu';
                lbl.style.color = '#dc2626';
            } else if (score === 2) {
                bar.style.width = '55%';
                bar.style.background = '#f59e0b';
                lbl.textContent = 'Trung bình';
                lbl.style.color = '#d97706';
            } else if (score === 3) {
                bar.style.width = '80%';
                bar.style.background = '#2563eb';
                lbl.textContent = 'Khá tốt';
                lbl.style.color = '#2563eb';
            } else {
                bar.style.width = '100%';
                bar.style.background = '#10b981';
                lbl.textContent = 'Rất mạnh';
                lbl.style.color = '#059669';
            }
        }

        field.addEventListener('input', update);
        update();
    }

    /** Tự động gắn bộ đếm ký tự cho textarea có maxlength hoặc input có data-counter="true" */
    function enhanceCharCounter(field) {
        var max = field.getAttribute('maxlength');
        if (!max || Number(max) <= 0) return;
        var shouldShow = field.tagName === 'TEXTAREA' || field.dataset.counter === 'true';
        if (!shouldShow) return;

        var group = field.closest('.form-group');
        if (!group || group.querySelector('.pro-char-counter')) return;

        var counter = document.createElement('span');
        counter.className = 'pro-char-counter';
        counter.setAttribute('aria-live', 'polite');

        var meta = document.createElement('div');
        meta.className = 'pro-field-meta';
        var existingHint = group.querySelector('.form-hint');
        if (existingHint) {
            existingHint.style.marginTop = '0';
            meta.appendChild(existingHint);
        }
        meta.appendChild(counter);

        var errEl = group.querySelector('.field-error');
        if (errEl) {
            group.insertBefore(meta, errEl);
        } else {
            group.appendChild(meta);
        }

        var maxNum = Number(max);
        function syncCount() {
            var len = (field.value || '').length;
            counter.textContent = len + ' / ' + maxNum;
            counter.classList.toggle('warn', len >= maxNum * 0.85 && len < maxNum);
            counter.classList.toggle('limit', len >= maxNum);
        }
        field.addEventListener('input', syncCount);
        syncCount();
    }

    function init(form) {
        if (form.dataset.validateInited === '1') return;
        form.dataset.validateInited = '1';
        form.noValidate = true;

        var fields = getFields(form);
        var touched = {};

        fields.forEach(function (f) {
            enhancePasswordToggle(f);
            enhancePasswordStrength(f);
            enhanceCharCounter(f);
        });

        function validate(field) {
            var key = field.id || field.name;
            var msg = check(form, field);
            show(field, msg, !!touched[key]);
            return msg;
        }

        fields.forEach(function (f) {
            var key = f.id || f.name;
            f.addEventListener('blur', function () {
                // Tự động chuẩn hóa cắt khoảng trắng đầu/cuối cho text & email
                if ((f.type === 'text' || f.type === 'email') && f.dataset.origType !== 'password') {
                    var trimmed = f.value.trim();
                    if (trimmed !== f.value) f.value = trimmed;
                }
                touched[key] = true;
                validate(f);
            });

            var live = function () {
                if (touched[key] || f.getAttribute('aria-invalid') === 'true') validate(f);
                // Kiểm tra lại ô xác nhận khớp mật khẩu hoặc ô khoảng số liên kết (data-gte)
                fields.forEach(function (o) {
                    var oKey = o.id || o.name;
                    var linkedMatch = o.dataset.match && (o.dataset.match === f.name || o.dataset.match === f.id);
                    var linkedRange = o.dataset.gte && (o.dataset.gte === f.id || o.dataset.gte === f.name);
                    if ((linkedMatch || linkedRange) && (touched[oKey] || o.getAttribute('aria-invalid') === 'true' || String(o.value || '').trim() !== '')) {
                        validate(o);
                    }
                });
            };
            f.addEventListener('input', live);
            f.addEventListener('change', live);
        });

        form.addEventListener('submit', function (e) {
            var firstBad = null;
            fields.forEach(function (f) {
                var key = f.id || f.name;
                touched[key] = true;
                if (validate(f) && !firstBad) firstBad = f;
            });

            if (firstBad) {
                e.preventDefault();
                var grp = firstBad.closest('.form-group');
                if (grp) {
                    grp.classList.remove('shake');
                    void grp.offsetWidth;
                    grp.classList.add('shake');
                }
                firstBad.scrollIntoView({ behavior: 'smooth', block: 'center' });
                setTimeout(function () { firstBad.focus({ preventScroll: true }); }, 180);

                form.__busy = false;
                var submitBtn = form.querySelector('button[type="submit"]');
                if (submitBtn) {
                    submitBtn.disabled = false;
                    if (submitBtn.dataset.originalHtml) {
                        submitBtn.innerHTML = submitBtn.dataset.originalHtml;
                    } else if (submitBtn.dataset.originalText) {
                        submitBtn.textContent = submitBtn.dataset.originalText;
                    }
                }
                var pb = document.getElementById('navProgress');
                if (pb) pb.classList.remove('run');
                return;
            }

            // Chống bấm gửi lặp khi form hợp lệ (bỏ qua nếu form có data-confirm xử lý riêng)
            if (!form.hasAttribute('data-confirm') && !form.dataset.noAutoBusy) {
                var btn = form.querySelector('button[type="submit"]');
                if (btn && !btn.disabled && !btn.querySelector('.up-spin')) {
                    btn.dataset.originalHtml = btn.innerHTML;
                    btn.disabled = true;
                    btn.innerHTML = '<span class="pro-btn-spinner" aria-hidden="true"></span><span>Đang xử lý...</span>';
                }
            }
        });

        // Lỗi do server trả về: cuộn tới và focus trường lỗi đầu tiên
        var serverBad = form.querySelector('[aria-invalid="true"]');
        if (serverBad) {
            serverBad.scrollIntoView({ behavior: 'smooth', block: 'center' });
            serverBad.focus({ preventScroll: true });
        }
    }

    function boot() {
        document.querySelectorAll('form[data-validate]').forEach(init);
    }

    if (document.readyState === 'loading') {
        document.addEventListener('DOMContentLoaded', boot);
    } else {
        boot();
    }
})();
