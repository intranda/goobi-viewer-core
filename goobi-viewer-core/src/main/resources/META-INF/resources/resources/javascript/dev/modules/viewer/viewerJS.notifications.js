/**
 * This file is part of the Goobi viewer - a content presentation and management
 * application for digitized objects.
 *
 * Visit these websites for more information. - http://www.intranda.com -
 * http://digiverso.com
 *
 * This program is free software; you can redistribute it and/or modify it under the terms
 * of the GNU General Public License as published by the Free Software Foundation; either
 * version 2 of the License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT ANY
 * WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A
 * PARTICULAR PURPOSE. See the GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License along with this
 * program. If not, see <http://www.gnu.org/licenses/>.
 *
 * <Short Module Description>
 *
 * @version 21.04
 * @module viewerJS.notifications
 * @requires jQuery
 */
var viewerJS = (function (viewer) {
    'use strict';

    var _debug = false;

    viewer.notifications = {
        success: (titleAlert, message) => viewer.notifications.notify(titleAlert, message, 'success'),
        error: (titleAlert, message) => viewer.notifications.notify(titleAlert, message, 'error'),
        warn: (titleAlert, message) => viewer.notifications.notify(titleAlert, message, 'warning'),

        confirm: (message, confirmText, denyText, titleAlert, opts = {}) => {
            return viewer.translator.addTranslations(['cancel', 'ok', 'delete']).then(() => {
                confirmText = confirmText ? confirmText : viewerJS.translator.translate('delete');
                denyText = denyText ? denyText : viewerJS.translator.translate('cancel');

                const { icon = 'error', confirmButtonClass = 'btn btn--danger', cancelButtonClass = 'btn btn--default' } = opts;

                if (typeof Swal !== 'undefined') {
                    const swalOptions = {
                        scrollbarPadding: false,
                        title: titleAlert,
                        text: message,
                        icon: icon,
                        showCancelButton: true,
                        confirmButtonText: confirmText,
                        cancelButtonText: denyText,
                        buttonsStyling: false,
                        reverseButtons: true,
                        showClass: {
                            popup: '-sweetAlertShowAnimation',
                        },
                        hideClass: {
                            popup: '-sweetAlertHideAnimation',
                        },
                        customClass: {
                            confirmButton: confirmButtonClass,
                            cancelButton: cancelButtonClass,
                        },
                    };

                    return Swal.fire(swalOptions).then((result) => (result.isConfirmed ? Promise.resolve() : Promise.reject()));
                } else {
                    return window.confirm(message) ? Promise.resolve() : Promise.reject();
                }
            });
        },

        notify: (titleAlert, message, type) => {
            if (typeof Swal !== 'undefined') {
                return Swal.fire({
                    scrollbarPadding: false,
                    title: titleAlert,
                    text: message,
                    icon: type,
                    buttonsStyling: false,
                    showClass: {
                        popup: '-sweetAlertShowAnimation',
                    },
                    hideClass: {
                        popup: '-sweetAlertHideAnimation',
                    },
                    customClass: {
                        confirmButton: 'btn btn--full',
                        cancelButton: 'btn btn--default',
                    },
                });
            } else if (typeof sweetAlert !== 'undefined') {
                return swal(message, '', type);
            } else if (jQuery().overhang) {
                $('body').overhang({
                    type: type,
                    message: message,
                });
            } else {
                alert(message);
            }
        },
    };

    // DEFINE SWEETALERT TOAST (SMALL BOX NOTIFICATION) BEHAVIOUR
    const swalToast =
        typeof Swal !== 'undefined'
            ? Swal.mixin({
                  toast: true,
                  position: 'top-end',
                  background: '#1b2330',
                  showConfirmButton: false,
                  animation: true,
                  timer: 4000,
                  timerProgressBar: true,
                  didOpen: (toast) => {
                      toast.addEventListener('mouseenter', Swal.stopTimer);
                      toast.addEventListener('mouseleave', Swal.resumeTimer);
                  },
              })
            : {};

    // Toast queue for sequential display
    var toastQueue = [];
    var isShowingToast = false;
    let isShowingPersistentToast = false;
    const _translatorWaitMs = 3000;
    const _queueRetryMs = 500;
    let resumeTimer = null;

    /**
     * Runs the callback once the translator instance exists. viewerJS.init creates it, and in the main template that
     * happens after the messages of a page load are turned into toasts. If the initialisation never completes, the
     * callback runs after a short wait anyway, so no message is lost.
     *
     * @param {Function} callback called once without arguments
     */
    const whenTranslatorReady = (callback) => {
        if (viewer.translator?.addTranslations || !viewer.initialized?.subscribe) {
            callback();
            return;
        }
        let done = false;
        const runOnce = () => {
            if (!done) {
                done = true;
                callback();
            }
        };
        viewer.initialized.subscribe({ complete: runOnce });
        setTimeout(runOnce, _translatorWaitMs);
    };

    /**
     * Settles like the given promise, or rejects once the translator wait has passed.
     *
     * @param {Promise} promise the pending request
     * @returns {Promise} the request limited in time
     */
    const withinTranslatorWait = (promise) => Promise.race([promise, new Promise((resolve, reject) => setTimeout(reject, _translatorWaitMs))]);

    /**
     * Shows the next queued toast as soon as no SweetAlert dialog covers the screen any more.
     */
    const resumeQueueWhenFree = () => {
        resumeTimer = null;
        if (!Swal.isVisible()) {
            processToastQueue();
        } else if (toastQueue.length > 0) {
            resumeTimer = setTimeout(resumeQueueWhenFree, _queueRetryMs);
        }
    };

    /**
     * Shows the next queued toast. Error toasts stay until they are closed, so the message cannot vanish before it is read;
     * newer messages wait behind them. An open SweetAlert dialog is never replaced by a toast.
     */
    function processToastQueue() {
        if (isShowingToast || toastQueue.length === 0) {
            return;
        }
        if (Swal.isVisible()) {
            resumeTimer = resumeTimer || setTimeout(resumeQueueWhenFree, _queueRetryMs);
            return;
        }
        isShowingToast = true;
        const next = toastQueue.shift();
        const isError = next.type === 'error';

        const fire = (closeLabel) => {
            const params = {
                scrollbarPadding: false,
                icon: next.type,
                title: next.titleAlert,
                timer: isError ? 0 : 4000,
                timerProgressBar: !isError,
                showCloseButton: isError,
                didDestroy: () => {
                    isShowingToast = false;
                    isShowingPersistentToast = false;
                    resumeQueueWhenFree();
                },
            };
            if (closeLabel) {
                params.closeButtonAriaLabel = closeLabel;
            }
            isShowingPersistentToast = isError;
            swalToast.fire(params);
        };

        if (!isError) {
            fire();
            return;
        }
        whenTranslatorReady(() => {
            if (!viewer.translator?.addTranslations) {
                fire();
                return;
            }
            withinTranslatorWait(viewer.translator.addTranslations(['overlay__close']))
                .then(() => fire(viewer.translator.translate('overlay__close')))
                .catch(() => fire());
        });
    }

    document.addEventListener('keydown', (event) => {
        if (event.key === 'Escape' && !event.defaultPrevented && isShowingPersistentToast && typeof Swal !== 'undefined' && !document.body.classList.contains('modal-open')) {
            Swal.close();
        }
    });

    viewer.swaltoasts = {
        success: (titleAlert, message) => viewer.swaltoasts.toast(titleAlert, message, 'success'),
        error: (titleAlert, message) => viewer.swaltoasts.toast(titleAlert, message, 'error'),
        /**
         * Tells whether an error toast is open that waits to be closed by the user.
         *
         * @returns {Boolean} true while such a toast is shown
         */
        hasPersistentToast: () => isShowingPersistentToast,
        warn: (titleAlert, message) => viewer.swaltoasts.toast(titleAlert, message, 'warn'),

        toast: (titleAlert, message, type) => {
            if (typeof Swal !== 'undefined') {
                toastQueue.push({ titleAlert: titleAlert, type: type });
                processToastQueue();
            } else if (typeof sweetAlert !== 'undefined') {
                swal(message, '', type);
            } else if (jQuery().overhang) {
                $('body').overhang({
                    type: type,
                    message: message,
                });
            } else {
                alert(message);
            }
        },
        /**
         return viewer.swaltoasts if the status of event is "success". Otherwise return a psuedo viewer.swaltoasts which does nothing
         Use to filter messages from ajax requests so that only the success state produces a message:
         <code> event => viewer.swaltoasts.onSuccess(event).success("message")</code>
         **/
        onSuccess: function (event) {
            if (event.status == 'success') {
                return this;
            } else {
                return {
                    success: (titleAlert, message) => {},
                    error: (titleAlert, message) => {},
                    warn: (titleAlert, message) => {},
                };
            }
        },
    };

    function showJsfMessagesAsSweetAlert(e) {
        if (e === undefined) {
            if (!viewer.accessibility?.showErrorsInDialog?.()) {
                viewer.accessibility?.focusFirstInvalidField?.();
            }
        }
        if (e == undefined || (e.responseText && e.responseText.includes('<ul id="messages">'))) {
            //only apply if messages div has been updated
            let $messages = $('.messages #messages');
            //handle error messages
            $messages.children('.alert.alert-danger').each((index, child) => {
                //show error message
                let text = $(child).text();
                if (text && text.trim().length > 0) {
                    viewerJS.swaltoasts.error(text);
                    //scroll to first validation message
                    let $elementsWithValidationError = $('.-validation-message.-danger');
                    if ($elementsWithValidationError.length > 0) {
                        $elementsWithValidationError.get(0).scrollIntoView({ block: 'center' });
                    }
                }
            });
            //show success message
            $messages.children('.alert.alert-success').each((index, child) => {
                let text = $(child).text();
                if (text && text.trim().length > 0) {
                    viewerJS.swaltoasts.success(text);
                }
            });
        }
    }

    //post notification on ajax/success
    viewer.jsfAjax.success.subscribe((e) => {
        showJsfMessagesAsSweetAlert(e);
    });
    $(document).ready(() => showJsfMessagesAsSweetAlert());

    //confirmation dialogs for jsf control elements
    function initJsfConfirmationDialogs() {
        let dialogs = $('[data-require-confirmation="true"]');

        $('[data-require-confirmation="true"]').each((index, element) => {
            //store the original (jsf) event in the element. If initJsfConfirmationDialogs gets retriggered due to ajax without the element
            //being changed, the original jsf-call is kept as the original event
            if (!element.hasConfirmationEvent) {
                element.hasConfirmationEvent = true;
                element.originalEvent = element.onclick;
                element.onclick = (e) => {
                    const ds = e.currentTarget.dataset;

                    const alertIconName = ds.icon || 'error';
                    const alertIcon = alertIconName === 'warn' ? 'warning' : alertIconName;

                    const confirmButtonClass = ds.confirmButtonClass;
                    const cancelButtonClass = ds.cancelButtonClass;
                    const confirmButtonText = ds.confirmButtonText;
                    const cancelButtonText = ds.cancelButtonText;
                    const confirmationText = ds.confirmationText;

                    const opts = {
                        icon: alertIcon,
                        confirmButtonClass: confirmButtonClass,
                        cancelButtonClass: cancelButtonClass,
                    };

                    viewer.notifications
                        .confirm(undefined, confirmButtonText, cancelButtonText, confirmationText, opts)
                        .then(() => {
                            if (element.dataset.confirmationTarget) {
                                const target = document.querySelector(element.dataset.confirmationTarget);
                                if (target) {
                                    target.click();
                                }
                            } else if (element.originalEvent) {
                                element.originalEvent(e);
                            } else {
                                let form = $(element).closest('form').get(0);
                                form.requestSubmit(element);
                            }
                        })
                        .catch(() => {});
                    //return false to this event to stop submit action
                    return false;
                };
            }
        });
    }

    viewer.jsfAjax.success.subscribe((e) => {
        initJsfConfirmationDialogs();
    });
    $(document).ready(() => initJsfConfirmationDialogs());

    return viewer;
})(viewerJS || {}, jQuery);

// CommonJS export for Jest. No-op in the browser where `module` is undefined.
if (typeof module !== 'undefined' && module.exports) {
    module.exports = viewerJS;
}
