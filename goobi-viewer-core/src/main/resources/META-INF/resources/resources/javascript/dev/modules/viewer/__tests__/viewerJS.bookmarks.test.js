/**
 * Unit tests for the bookmark type handling of viewerJS.bookmarks.
 */
global.rxjs = { Subject: class {} };
const viewerJS = require('../viewerJS.bookmarks.js');
const $ = global.$;

describe('viewerJS.bookmarks', () => {
    const bookmarks = viewerJS.bookmarks;
    const list = {
        items: [
            { pi: 'REC1', order: null, logId: null },
            { pi: 'REC2', order: 3, logId: null },
        ],
    };

    beforeEach(() => {
        bookmarks.config = { userLoggedIn: false };
        bookmarks.typePage = false;
    });

    test('should treat anonymous page buttons as page bookmarks', () => {
        expect(bookmarks.isPageButton($('<button data-type="page"></button>'))).toBe(true);
        expect(bookmarks.isPageButton($('<button></button>'))).toBe(false);
    });

    test('should leave the bookmark type of logged-in users to the popup', () => {
        bookmarks.config.userLoggedIn = true;
        expect(bookmarks.isPageButton($('<button data-type="page"></button>'))).toBeUndefined();
    });

    test('should mark the page button as added for a logged-in user after saving an image via the popup', () => {
        bookmarks.config.userLoggedIn = true;
        bookmarks.typePage = true;
        bookmarks.bookmarkLists = [list];
        const $button = $('<button data-type="page"></button>');
        expect(bookmarks.contained('REC2', 3, undefined, bookmarks.isPageButton($button))).toBe(true);
        bookmarks.typePage = false;
        expect(bookmarks.contained('REC2', 3, undefined, bookmarks.isPageButton($button))).toBe(false);
    });

    test('should find a page bookmark only for the page type', () => {
        expect(bookmarks.inList(list, 'REC2', 3, undefined, true)).toBe(true);
        expect(bookmarks.inList(list, 'REC2', 3, undefined, false)).toBe(false);
        expect(bookmarks.inList(list, 'REC2', 4, undefined, true)).toBe(false);
    });

    test('should find a record bookmark only for the record type', () => {
        expect(bookmarks.inList(list, 'REC1', 1, undefined, false)).toBe(true);
        expect(bookmarks.inList(list, 'REC1', 1, undefined, true)).toBe(false);
    });

    test('should escape the list name in the confirmation', () => {
        bookmarks.config.userLoggedIn = true;
        bookmarks.bookmarkLists = [{ id: 7, name: '<img src=x onerror=alert(1)> $& list', items: [] }];
        bookmarks.translator = { translate: (key) => (key === 'bookmarkList_addToBookmarkListSuccess' ? 'Saved to {0}.' : key) };
        expect(bookmarks.addedMessage(7)).toBe('Saved to &lt;img src=x onerror=alert(1)&gt; $&amp; list.');
    });

    test('should name the session list for anonymous users', () => {
        bookmarks.bookmarkLists = [{ id: 0, name: 'session', items: [] }];
        bookmarks.translator = { translate: (key) => (key === 'bookmarkList_addToBookmarkListSuccess' ? 'Saved to {0}.' : 'My list') };
        expect(bookmarks.addedMessage(0)).toBe('Saved to My list.');
    });

    test('should find exactly the record or page entry', () => {
        const mixed = {
            items: [
                { id: 1, pi: 'X', order: 5 },
                { id: 2, pi: 'X' },
                { id: 3, pi: 'X', order: 7 },
            ],
        };
        expect(bookmarks.getItem(mixed, 'X').id).toBe(2);
        expect(bookmarks.getItem(mixed, 'X', '7').id).toBe(3);
        expect(bookmarks.getItem(mixed, 'X', 5).id).toBe(1);
        expect(bookmarks.getItem(mixed, 'Y')).toBeUndefined();
    });

    test('should confirm a stored bookmark only', async () => {
        const success = jest.fn();
        viewerJS.swaltoasts = { success };
        bookmarks.getUrl = () => '/bookmarks/0/';
        bookmarks.bookmarkLists = [{ id: 0, name: 'session', items: [] }];
        bookmarks.translator = { translate: (key) => key };
        global.fetch = jest.fn(() => Promise.resolve({ ok: false, status: 409, json: () => Promise.resolve({ status: 409 }) }));
        await bookmarks.addToBookmarkList(0, 'REC1');
        expect(success).not.toHaveBeenCalled();
        global.fetch = jest.fn(() => Promise.resolve({ ok: true, status: 200, json: () => Promise.resolve({ success: true }) }));
        await bookmarks.addToBookmarkList(0, 'REC1');
        expect(success).toHaveBeenCalledTimes(1);
    });

    test('should fall back to the configured type when none is given', () => {
        expect(bookmarks.inList(list, 'REC1', 1)).toBe(true);
        bookmarks.typePage = true;
        expect(bookmarks.inList(list, 'REC2', 3)).toBe(true);
    });
});
