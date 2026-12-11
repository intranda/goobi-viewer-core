/**
 * Unit tests for viewerJS.accessibility.
 *
 * Pure DOM helpers — no third-party deps. Each test sets up its own
 * fixture and exercises the corresponding method. We do not call
 * init() because most of its work delegates to these methods, and
 * exercising init() would re-bind global keydown handlers across tests.
 */
const viewerJS = require('../viewerJS.accessibility.js');
const a11y = viewerJS.accessibility;

describe('triggerClick', () => {
    test('calls click() on the element when Enter is pressed', () => {
        const btn = document.createElement('span');
        btn.click = jest.fn();
        const e = { key: 'Enter', preventDefault: jest.fn() };
        a11y.triggerClick.call(btn, e);
        expect(e.preventDefault).toHaveBeenCalled();
        expect(btn.click).toHaveBeenCalled();
    });

    test('calls click() on the element when Space is pressed', () => {
        const btn = document.createElement('span');
        btn.click = jest.fn();
        const e = { key: ' ', preventDefault: jest.fn() };
        a11y.triggerClick.call(btn, e);
        expect(btn.click).toHaveBeenCalled();
    });

    test('does nothing for any other key', () => {
        const btn = document.createElement('span');
        btn.click = jest.fn();
        const e = { key: 'a', preventDefault: jest.fn() };
        a11y.triggerClick.call(btn, e);
        expect(btn.click).not.toHaveBeenCalled();
        expect(e.preventDefault).not.toHaveBeenCalled();
    });
});

describe('checkSidebar', () => {
    const skipLink = () => document.getElementById('skip-to-sidebar');
    const renderTarget = () => {
        document.getElementById('sidebar').getClientRects = () => [{}];
    };

    test('does nothing when the skip link is missing', () => {
        document.body.innerHTML = '<div id="sidebarGroup"><span>x</span></div>';
        expect(() => a11y.checkSidebar()).not.toThrow();
    });

    test('hides the skip link when its target is missing', () => {
        document.body.innerHTML = '<a id="skip-to-sidebar" href="#sidebar">Skip</a>';
        a11y.checkSidebar();
        expect(skipLink().style.display).toBe('none');
    });

    test('shows the skip link when the sidebar group has children and the target is rendered', () => {
        document.body.innerHTML = `
            <aside id="sidebar"><div id="sidebarGroup"><div>content</div></div></aside>
            <a id="skip-to-sidebar" href="#sidebar" style="display:none">Skip</a>`;
        renderTarget();
        a11y.checkSidebar();
        expect(skipLink().style.display).toBe('');
    });

    test('shows the skip link when the sidebar group has only text content', () => {
        document.body.innerHTML = `
            <aside id="sidebar"><div id="sidebarGroup">just text</div></aside>
            <a id="skip-to-sidebar" href="#sidebar" style="display:none">Skip</a>`;
        renderTarget();
        a11y.checkSidebar();
        expect(skipLink().style.display).toBe('');
    });

    test('hides the skip link when the sidebar group is empty', () => {
        document.body.innerHTML = `
            <aside id="sidebar"><div id="sidebarGroup"></div></aside>
            <a id="skip-to-sidebar" href="#sidebar">Skip</a>`;
        renderTarget();
        a11y.checkSidebar();
        expect(skipLink().style.display).toBe('none');
    });

    test('hides the skip link when the page has no sidebar group and the sidebar is not rendered', () => {
        document.body.innerHTML = `
            <aside id="sidebar"><div class="sidebar__inner"></div></aside>
            <a id="skip-to-sidebar" href="#sidebar">Skip</a>`;
        a11y.checkSidebar();
        expect(skipLink().style.display).toBe('none');
    });

    test('shows the skip link on pages without a sidebar group when the sidebar is rendered', () => {
        document.body.innerHTML = `
            <aside id="sidebar"><div class="sidebar__inner"><div>facets</div></div></aside>
            <a id="skip-to-sidebar" href="#sidebar" style="display:none">Skip</a>`;
        renderTarget();
        a11y.checkSidebar();
        expect(skipLink().style.display).toBe('');
    });
});

describe('detectKeyboardUsage', () => {
    beforeEach(() => {
        // Reset the body class between tests since the listeners are
        // installed once and read/write `document.body.classList`.
        document.body.className = '';
    });

    test('Tab keydown adds the using-keyboard class', () => {
        a11y.detectKeyboardUsage();
        document.body.dispatchEvent(new KeyboardEvent('keydown', { key: 'Tab', keyCode: 9, bubbles: true }));
        expect(document.body.classList.contains('using-keyboard')).toBe(true);
    });

    test('mousedown removes the using-keyboard class', () => {
        // Note: detectKeyboardUsage was already called in the previous
        // test (handler stays bound). Adding the class first proves the
        // mousedown branch works.
        document.body.classList.add('using-keyboard');
        document.body.dispatchEvent(new MouseEvent('mousedown', { bubbles: true }));
        expect(document.body.classList.contains('using-keyboard')).toBe(false);
    });

    test('non-Tab keydown does not add the class', () => {
        document.body.dispatchEvent(new KeyboardEvent('keydown', { key: 'a', keyCode: 65, bubbles: true }));
        expect(document.body.classList.contains('using-keyboard')).toBe(false);
    });
});

describe('findPseudoBtns', () => {
    test('binds keydown handlers on every [role="button"] in the DOM', () => {
        document.body.innerHTML = `
            <span role="button" id="b1">A</span>
            <span role="button" id="b2">B</span>
            <span id="not-a-button">C</span>`;
        const b1 = document.getElementById('b1');
        b1.click = jest.fn();

        a11y.findPseudoBtns();

        // Pressing Enter on a pseudo-button now triggers click().
        b1.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }));
        expect(b1.click).toHaveBeenCalled();
    });

    test('also handles pseudo buttons added after the initialisation', () => {
        a11y.findPseudoBtns();
        document.body.innerHTML = '<span role="button" id="late">Spät</span>';
        const late = document.getElementById('late');
        late.click = jest.fn();
        late.dispatchEvent(new KeyboardEvent('keydown', { key: ' ', bubbles: true }));
        expect(late.click).toHaveBeenCalledTimes(1);
    });

    test('does not take over keys of controls inside a pseudo button', () => {
        a11y.findPseudoBtns();
        document.body.innerHTML = '<div role="button" id="outer"><input id="inner" /></div>';
        const outer = document.getElementById('outer');
        outer.click = jest.fn();
        document.getElementById('inner').dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }));
        expect(outer.click).not.toHaveBeenCalled();
    });

    test('leaves elements without role="button" alone', () => {
        document.body.innerHTML = '<span id="plain">x</span>';
        const plain = document.getElementById('plain');
        plain.click = jest.fn();

        a11y.findPseudoBtns();

        plain.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }));
        expect(plain.click).not.toHaveBeenCalled();
    });
});

describe('confirmSelectChanges', () => {
    let onChange;

    beforeAll(() => {
        a11y.confirmSelectChanges();
    });

    const setup = (confirm = true) => {
        document.body.innerHTML = `
            <select id="s" ${confirm ? 'data-change-on-confirm' : ''}>
                <option value="a">A</option><option value="b">B</option><option value="c">C</option>
            </select>`;
        const select = document.getElementById('s');
        onChange = jest.fn();
        select.addEventListener('change', onChange);
        select.focus();
        select.dispatchEvent(new FocusEvent('focusin', { bubbles: true }));
        return select;
    };

    const arrowChange = (select, value) => {
        select.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowDown', bubbles: true }));
        select.value = value;
        select.dispatchEvent(new Event('change', { bubbles: true }));
    };

    test('applies a mouse selection at once', () => {
        const select = setup();
        select.value = 'b';
        select.dispatchEvent(new Event('change', { bubbles: true }));
        expect(onChange).toHaveBeenCalledTimes(1);
    });

    test('holds an arrow key change back until Enter', () => {
        const select = setup();
        arrowChange(select, 'b');
        expect(onChange).not.toHaveBeenCalled();
        select.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }));
        expect(onChange).toHaveBeenCalledTimes(1);
        expect(select.value).toBe('b');
    });

    test('restores the applied value when the select loses focus', () => {
        const select = setup();
        arrowChange(select, 'c');
        select.dispatchEvent(new FocusEvent('focusout', { bubbles: true }));
        expect(select.value).toBe('a');
        expect(onChange).not.toHaveBeenCalled();
    });

    test('restores the applied value on Escape', () => {
        const select = setup();
        arrowChange(select, 'b');
        select.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
        expect(select.value).toBe('a');
        expect(onChange).not.toHaveBeenCalled();
    });

    test('takes a mouse selection as the applied value', () => {
        const select = setup();
        select.value = 'b';
        select.dispatchEvent(new Event('change', { bubbles: true }));
        arrowChange(select, 'c');
        select.dispatchEvent(new FocusEvent('focusout', { bubbles: true }));
        expect(select.value).toBe('b');
    });

    test('leaves selects without the attribute alone', () => {
        const select = setup(false);
        arrowChange(select, 'b');
        expect(onChange).toHaveBeenCalledTimes(1);
    });
});

describe('restoreFocusAfterAjax', () => {
    const stream = () => {
        const listeners = [];
        return { subscribe: (fn) => listeners.push(fn), next: () => listeners.forEach((fn) => fn()) };
    };

    const setup = () => {
        const ajax = { begin: stream(), success: stream() };
        a11y.restoreFocusAfterAjax(ajax);
        document.body.innerHTML = '<form id="form"><button id="toggle">Toggle</button><input id="other" /></form>';
        return ajax;
    };

    const rerender = () => {
        document.getElementById('form').innerHTML = '<button id="toggle">Toggle</button><input id="other" />';
    };

    test('focuses the re-rendered element when the focus fell back to the body', () => {
        const ajax = setup();
        document.getElementById('toggle').focus();
        ajax.begin.next();
        rerender();
        expect(document.activeElement).toBe(document.body);
        ajax.success.next();
        expect(document.activeElement).toBe(document.getElementById('toggle'));
    });

    test('keeps a focus the response moved somewhere else', () => {
        const ajax = setup();
        document.getElementById('toggle').focus();
        ajax.begin.next();
        document.getElementById('other').focus();
        ajax.success.next();
        expect(document.activeElement.id).toBe('other');
    });

    test('does nothing when the element is gone after the response', () => {
        const ajax = setup();
        document.getElementById('toggle').focus();
        ajax.begin.next();
        document.getElementById('form').innerHTML = '';
        expect(() => ajax.success.next()).not.toThrow();
        expect(document.activeElement).toBe(document.body);
    });

    test('does nothing without the ajax event streams', () => {
        expect(() => a11y.restoreFocusAfterAjax({})).not.toThrow();
    });
});

describe('dialog errors after a page reload', () => {
    const fixture = (formAttrs) => `
        <div class="messages"><ul id="messages"><li class="alert alert-danger"> Falsches Passwort </li></ul></div>
        <button data-target="#loginDialog">Anmelden</button>
        <div class="modal" id="loginDialog">
            <form id="loginForm" ${formAttrs}>
                <div id="loginError" data-form-errors="true" hidden></div>
                <input class="field" id="user" type="text" />
                <input class="field" id="pass" type="password" />
            </form>
        </div>`;

    const storeSubmit = (time = Date.now()) => sessionStorage.setItem('goobiViewerDialogSubmit', JSON.stringify({ form: 'loginForm', time }));

    beforeAll(() => {
        a11y.rememberDialogSubmits();
    });

    function showModalStub() {
        this.trigger('shown.bs.modal');
        return this;
    }

    beforeEach(() => {
        sessionStorage.clear();
        $.fn.modal = jest.fn(showModalStub);
        jest.useFakeTimers();
    });

    afterEach(() => {
        jest.useRealTimers();
        delete viewerJS.swaltoasts;
    });

    const showErrors = () => {
        const shown = a11y.showErrorsInDialog();
        jest.runAllTimers();
        return shown;
    };

    test('remembers the submit of an opted-in dialog form only', () => {
        document.body.innerHTML = fixture('data-reopen-on-error="true"');
        document.getElementById('loginForm').dispatchEvent(new Event('submit', { bubbles: true, cancelable: true }));
        expect(JSON.parse(sessionStorage.getItem('goobiViewerDialogSubmit')).form).toBe('loginForm');

        sessionStorage.clear();
        document.body.innerHTML = fixture('');
        document.getElementById('loginForm').dispatchEvent(new Event('submit', { bubbles: true, cancelable: true }));
        expect(sessionStorage.getItem('goobiViewerDialogSubmit')).toBeNull();
    });

    test('moves the error into the dialog, marks the fields and focuses the named field', () => {
        document.body.innerHTML = fixture('data-reopen-on-error="true" data-error-focus="#pass" data-error-fields=".field"');
        storeSubmit();
        expect(showErrors()).toBe(true);
        const box = document.getElementById('loginError');
        expect(box.hidden).toBe(false);
        expect(box.textContent).toBe('Falsches Passwort');
        expect(document.querySelectorAll('#messages li')).toHaveLength(0);
        expect(document.getElementById('pass').getAttribute('aria-invalid')).toBe('true');
        expect(document.getElementById('user').getAttribute('aria-describedby')).toBe('loginError');
        expect($.fn.modal).toHaveBeenCalledWith('show');
        expect(document.activeElement.id).toBe('pass');
        expect(sessionStorage.getItem('goobiViewerDialogSubmit')).toBeNull();
    });

    test('focuses the message when no field is named, and resets everything when the dialog closes', () => {
        document.body.innerHTML = fixture('data-reopen-on-error="true" data-error-fields=".field"');
        document.getElementById('pass').setAttribute('aria-describedby', 'passHelp');
        const trigger = document.querySelector('[data-target="#loginDialog"]');
        trigger.getClientRects = () => [{}];
        storeSubmit();
        showErrors();
        expect(document.activeElement.id).toBe('loginError');
        expect(document.getElementById('pass').getAttribute('aria-describedby')).toBe('passHelp loginError');
        $('#loginDialog').trigger('hidden.bs.modal');
        expect(document.getElementById('loginError').hidden).toBe(true);
        expect(document.getElementById('pass').hasAttribute('aria-invalid')).toBe(false);
        expect(document.getElementById('pass').getAttribute('aria-describedby')).toBe('passHelp');
        expect(document.getElementById('user').hasAttribute('aria-describedby')).toBe(false);
        expect(document.activeElement).toBe(trigger);
    });

    test('does not repeat a message the form already shows next to a field', () => {
        document.body.innerHTML = fixture('data-reopen-on-error="true"');
        document.getElementById('loginForm').insertAdjacentHTML('beforeend', '<span>Falsches Passwort</span>');
        storeSubmit();
        expect(showErrors()).toBe(true);
        expect(document.getElementById('loginError').hidden).toBe(true);
        expect(document.querySelectorAll('#messages li')).toHaveLength(0);
        expect(document.activeElement.id).toBe('user');
    });

    test('leaves the messages alone without a recent dialog submit', () => {
        document.body.innerHTML = fixture('data-reopen-on-error="true"');
        expect(showErrors()).toBe(false);
        storeSubmit(Date.now() - 120000);
        expect(showErrors()).toBe(false);
        expect(document.querySelectorAll('#messages li')).toHaveLength(1);
        expect($.fn.modal).not.toHaveBeenCalled();
    });

    const collapsedFixture = (controlInDialog) => {
        document.body.innerHTML = fixture('data-reopen-on-error="true" data-error-reveal="#openPart"');
        (controlInDialog ? document.getElementById('loginDialog') : document.body).insertAdjacentHTML('afterbegin', '<button id="openPart"></button>');
        document.getElementById('loginDialog').style.display = 'none';
        const form = document.getElementById('loginForm');
        form.style.display = 'none';
        return form;
    };

    test('opens the collapsed part of the dialog before showing the dialog', () => {
        const form = collapsedFixture(true);
        const order = [];
        document.getElementById('openPart').addEventListener('click', () => {
            order.push(`reveal after ${$.fn.modal.mock.calls.length} show calls`);
            form.style.display = 'block';
        });
        storeSubmit();
        expect(showErrors()).toBe(true);
        expect(order).toEqual(['reveal after 0 show calls']);
        expect($.fn.modal).toHaveBeenCalledWith('show');
        expect(document.getElementById('loginError').textContent).toBe('Falsches Passwort');
    });

    test('leaves the messages alone when the opening control is not part of the dialog', () => {
        collapsedFixture(false);
        const clicked = jest.fn();
        document.getElementById('openPart').addEventListener('click', clicked);
        storeSubmit();
        expect(showErrors()).toBe(false);
        expect(clicked).not.toHaveBeenCalled();
        expect(document.querySelectorAll('#messages li')).toHaveLength(1);
        expect($.fn.modal).not.toHaveBeenCalled();
    });

    test('leaves the messages alone when the opening control cannot be looked up', () => {
        document.body.innerHTML = fixture('data-reopen-on-error="true" data-error-reveal="[["');
        storeSubmit();
        expect(showErrors()).toBe(false);
        expect(document.querySelectorAll('#messages li')).toHaveLength(1);
        expect($.fn.modal).not.toHaveBeenCalled();
    });

    test('shows the messages as escaped toasts when the form stays hidden', () => {
        collapsedFixture(true);
        document.querySelector('#messages li').textContent = `Name <b>x</b> & "y" 'z' vergeben`;
        const error = jest.fn();
        viewerJS.swaltoasts = { error };
        storeSubmit();
        expect(showErrors()).toBe(true);
        expect($.fn.modal).not.toHaveBeenCalled();
        expect(error).toHaveBeenCalledWith('Name &lt;b&gt;x&lt;/b&gt; &amp; &quot;y&quot; &#39;z&#39; vergeben');
        const box = document.getElementById('loginError');
        expect(box.hidden).toBe(true);
        expect(box.textContent).toBe('');
    });

    test('never focuses a field that is not displayed', () => {
        document.body.innerHTML = fixture('data-reopen-on-error="true"');
        document.getElementById('user').parentElement.insertAdjacentHTML('afterbegin', '<div style="display: none"><input id="trap" type="text" /></div>');
        document.querySelector('#messages li').textContent = '';
        document.getElementById('messages').insertAdjacentHTML('beforeend', '<li class="alert alert-danger">Text im Formular</li>');
        document.getElementById('loginForm').insertAdjacentHTML('beforeend', '<p>Text im Formular</p>');
        storeSubmit();
        expect(showErrors()).toBe(true);
        expect(document.activeElement.id).toBe('user');
    });

    test('shows message text as text, never as markup', () => {
        document.body.innerHTML = fixture('data-reopen-on-error="true"');
        document.querySelector('#messages li').textContent = 'Name <img src=x onerror=alert(1)> vergeben';
        storeSubmit();
        expect(showErrors()).toBe(true);
        const box = document.getElementById('loginError');
        expect(box.querySelector('img')).toBeNull();
        expect(box.textContent).toBe('Name <img src=x onerror=alert(1)> vergeben');
    });

    test('does nothing when the page has no error messages', () => {
        document.body.innerHTML = fixture('data-reopen-on-error="true"');
        document.getElementById('messages').innerHTML = '';
        storeSubmit();
        expect(a11y.showErrorsInDialog()).toBe(false);
        expect(document.getElementById('loginError').hidden).toBe(true);
    });
});

describe('invalid fields after a page reload', () => {
    test('the first field marked invalid in an opted-in form takes the focus', () => {
        document.body.innerHTML = `
            <form data-focus-invalid="true">
                <input id="name" type="text" />
                <input id="email" type="email" aria-invalid="true" />
                <textarea id="message" aria-invalid="true"></textarea>
            </form>`;
        expect(a11y.focusFirstInvalidField()).toBe(true);
        expect(document.activeElement.id).toBe('email');
    });

    test('forms that did not opt in and forms without errors keep the focus where it is', () => {
        document.body.innerHTML = `
            <form><input id="other" aria-invalid="true" /></form>
            <form data-focus-invalid="true"><input id="fine" /></form>`;
        expect(a11y.focusFirstInvalidField()).toBe(false);
        expect(document.activeElement).toBe(document.body);
    });
});

describe('announce', () => {
    beforeEach(() => {
        document.body.innerHTML = '';
        jest.useFakeTimers();
    });

    afterEach(() => {
        jest.useRealTimers();
    });

    test('writes the message into one shared status region', () => {
        a11y.announce('In Zwischenablage kopiert');
        jest.runAllTimers();
        a11y.announce('Noch einmal');
        jest.runAllTimers();
        const regions = document.querySelectorAll('#viewerAnnouncer');
        expect(regions).toHaveLength(1);
        expect(regions[0].getAttribute('role')).toBe('status');
        expect(regions[0].textContent).toBe('Noch einmal');
    });

    test('ignores empty messages', () => {
        a11y.announce('');
        jest.runAllTimers();
        expect(document.getElementById('viewerAnnouncer')).toBeNull();
    });
});
