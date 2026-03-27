var FieldTypeEditor = {
    serviceUrl: '',
    columns: [],
    changes: {},
    tableName: '',
    formName: '',
    dbType: 'mysql',
    allowedTypes: [],
    rowSizeData: null,
    usedColumnsData: null,

    open: function() {
        var formDef = null;
        if (typeof CustomBuilder !== 'undefined' && CustomBuilder.data) {
            formDef = CustomBuilder.data;
        }

        if (!formDef || !formDef.properties || !formDef.properties.tableName) {
            $('#fieldTypeEditorPanel').html('<div class="fte-error">No table name found. Please ensure the form has a table name configured.</div>');
            return;
        }

        this.tableName = formDef.properties.tableName;
        this.formName = formDef.properties.name || this.tableName;
        this.changes = {};
        this.dbType = 'mysql';
        this.allowedTypes = [];
        this.rowSizeData = null;
        this.usedColumnsData = null;
        this.renderPanel();
        this.loadAll();
    },

    renderPanel: function() {
        var html =
            '<div class="fte-header">' +
                '<div class="fte-header-main">' +
                    '<h3><i class="las la-database"></i> Field Type Editor <span class="fte-table-name"></span></h3>' +
                '</div>' +
                '<div class="fte-header-bar" style="display:none">' +
                    '<span class="fte-rs-bar-label">Row Size</span>' +
                    '<div class="fte-rs-bar-track"><div class="fte-rs-bar"></div></div>' +
                    '<span class="fte-rs-bar-val"></span>' +
                '</div>' +
            '</div>' +
            '<div class="fte-body">' +
                '<div class="fte-loading"><i class="las la-spinner la-spin"></i><br>Loading...</div>' +
            '</div>' +
            '<div class="fte-footer">' +
                '<span class="fte-status">No changes</span>' +
                '<div class="fte-footer-actions">' +
                    '<button class="fte-select-orphaned-btn" style="display:none">Select Orphaned for Drop</button>' +
                    '<button class="fte-apply-btn" disabled>Apply Changes</button>' +
                '</div>' +
            '</div>';

        $('#fieldTypeEditorPanel').html(html);

        // Shared hover dropdown (singleton)
        if ($('#fte-hover-dd').length === 0) {
            $('body').append('<div id="fte-hover-dd"><div class="fte-hover-dd-inner"></div></div>');
        }

        var self = this;
        $('.fte-apply-btn').click(function() { self.showConfirmation(); });
        $('.fte-select-orphaned-btn').click(function() { self.selectOrphanedForDrop(); });

        // Delegated hover handlers (set once per panel render)
        $('#fieldTypeEditorPanel').off('mouseenter.ftedd mouseleave.ftedd');
        $('#fieldTypeEditorPanel').on('mouseenter.ftedd', '.fte-used-in-tag', function() {
            var refs = $(this).data('refs');
            if (!refs) return;
            var html = '<div class="fte-hover-dd-title"><i class="las la-file-alt"></i> Used in</div>';
            for (var i = 0; i < refs.length; i++) {
                html += '<div class="fte-hover-dd-row">' +
                    '<span class="fte-hover-dd-app">' + self.escapeHtml(refs[i].appId) + ' v' + refs[i].appVersion + '</span>' +
                    '<span class="fte-hover-dd-form">' + self.escapeHtml(refs[i].formName) + '</span>' +
                '</div>';
            }
            self.positionDropdown($(this), html);
        }).on('mouseleave.ftedd', '.fte-used-in-tag', function(e) {
            if (!$(e.relatedTarget).closest('#fte-hover-dd').length) self.hideDropdown();
        });

        $('#fieldTypeEditorPanel').on('mouseenter.ftedd', '.fte-orphaned-has-data', function() {
            var $tag = $(this);
            var colName = $tag.closest('tr').data('col');
            var cached = $tag.data('samples-loaded');
            if (cached) {
                self.positionDropdown($tag, cached);
                return;
            }
            self.positionDropdown($tag, '<div class="fte-hover-dd-loading"><i class="las la-spinner la-spin"></i> Loading...</div>');
            $.ajax({
                url: self.serviceUrl,
                data: { action: 'sampleColumnData', tableName: self.tableName, column: colName },
                dataType: 'json',
                success: function(data) {
                    var html = '<div class="fte-hover-dd-title"><i class="las la-database"></i> Sample data</div>';
                    if (data.samples && data.samples.length > 0) {
                        for (var i = 0; i < data.samples.length; i++) {
                            html += '<div class="fte-hover-dd-row fte-hover-dd-sample">' + self.escapeHtml(String(data.samples[i])) + '</div>';
                        }
                    } else {
                        html += '<div class="fte-hover-dd-row fte-hover-dd-empty">No data found</div>';
                    }
                    $tag.data('samples-loaded', html);
                    if ($tag.is(':hover') || $('#fte-hover-dd:hover').length) {
                        self.positionDropdown($tag, html);
                    }
                },
                error: function() {
                    var html = '<div class="fte-hover-dd-row fte-hover-dd-empty">Failed to load samples</div>';
                    $tag.data('samples-loaded', html);
                }
            });
        }).on('mouseleave.ftedd', '.fte-orphaned-has-data', function(e) {
            if (!$(e.relatedTarget).closest('#fte-hover-dd').length) self.hideDropdown();
        });

        $('#fte-hover-dd').off('mouseleave.ftedd').on('mouseleave.ftedd', function(e) {
            if (!$(e.relatedTarget).closest('#fieldTypeEditorPanel').length) self.hideDropdown();
        });
    },

    loadAll: function() {
        var self = this;
        var columnsResult = null;
        var rowSizeResult = null;
        var usedColsResult = null;
        var loadError = null;
        var pending = 3;

        function checkDone() {
            pending--;
            if (pending > 0) return;
            if (loadError) {
                $('.fte-body').html('<div class="fte-error">' + self.escapeHtml(loadError) + '</div>');
                return;
            }
            if (!columnsResult.exists) {
                $('.fte-body').html('<div class="fte-error">Table <b>' + self.escapeHtml(columnsResult.tableName) + '</b> does not exist yet.<br>Submit the form once to create the table.</div>');
                $('.fte-table-name').text('(' + columnsResult.tableName + ')');
                return;
            }
            self.columns = columnsResult.columns;
            self.dbType = columnsResult.dbType || 'mysql';
            self.allowedTypes = columnsResult.allowedTypes || [];
            self.rowSizeData = rowSizeResult;
            self.usedColumnsData = usedColsResult;
            $('.fte-table-name').text('(' + columnsResult.tableName + ')');
            self.renderCombined();
        }

        $.ajax({
            url: this.serviceUrl,
            data: { action: 'getColumns', tableName: this.tableName },
            dataType: 'json',
            success: function(data) { columnsResult = data; checkDone(); },
            error: function(xhr) { loadError = 'Failed to load columns: ' + (xhr.responseText || 'Unknown error'); checkDone(); }
        });

        $.ajax({
            url: this.serviceUrl,
            data: { action: 'getRowSizeInfo', tableName: this.tableName },
            dataType: 'json',
            success: function(data) { rowSizeResult = data; checkDone(); },
            error: function() { rowSizeResult = null; checkDone(); } // non-fatal
        });

        $.ajax({
            url: this.serviceUrl,
            data: { action: 'getUsedColumns', tableName: this.tableName },
            dataType: 'json',
            success: function(data) { usedColsResult = data; checkDone(); },
            error: function() { usedColsResult = null; checkDone(); } // non-fatal
        });
    },

    renderCombined: function() {
        // Build column name -> row size info map
        var rsMap = {};
        if (this.rowSizeData && this.rowSizeData.columns) {
            for (var i = 0; i < this.rowSizeData.columns.length; i++) {
                var rc = this.rowSizeData.columns[i];
                rsMap[rc.name] = rc;
            }
        }

        // Build used-column map: colName -> array of {formId, formName, appId, appVersion}
        var usedColMap = {};
        var hasUsedData = this.usedColumnsData && this.usedColumnsData.usedColumns
            && typeof this.usedColumnsData.usedColumns === 'object'
            && !Array.isArray(this.usedColumnsData.usedColumns);
        if (hasUsedData) {
            usedColMap = this.usedColumnsData.usedColumns;
        }

        var hasRowSize = this.rowSizeData && this.rowSizeData.exists && this.rowSizeData.rowSizeLimit > 0;
        var hasByteInfo = hasRowSize;
        var hasRowSizeBar = hasRowSize;
        if (hasRowSizeBar) {
            var total = this.rowSizeData.totalEstimatedBytes;
            var limit = this.rowSizeData.rowSizeLimit;
            var pct = Math.min(100, Math.round(total / limit * 100));
            var barClass = pct >= 90 ? 'fte-bar-danger' : pct >= 70 ? 'fte-bar-warning' : 'fte-bar-ok';
            var numClass = pct >= 90 ? 'fte-rs-danger' : pct >= 70 ? 'fte-rs-warning' : 'fte-rs-ok';
            $('.fte-rs-bar').addClass(barClass).css('width', pct + '%');
            $('.fte-rs-bar-val').html(
                '<span class="' + numClass + '">' + total.toLocaleString() + '</span>' +
                ' / ' + limit.toLocaleString() + ' bytes' +
                ' <span class="' + numClass + '">(' + pct + '%)</span>'
            );
            $('.fte-header-bar').show();
        }

        var allowedTypes = this.allowedTypes;

        var html = '<table class="fte-table">' +
            '<thead><tr>' +
                '<th class="fte-th-no">#</th>' +
                '<th>Column</th>' +
                '<th>Current Type</th>' +
                '<th>New Type</th>' +
                '<th class="fte-th-status">Status</th>' +
                (hasByteInfo ? '<th class="fte-th-right">Inline Bytes</th>' : '') +
                (hasByteInfo ? '<th class="fte-th-center" title="Indexed"><i class="las la-key"></i></th>' : '') +
            '</tr></thead>' +
            '<tbody>';

        var rowNum = 0;
        var orphanedCount = 0;
        for (var i = 0; i < this.columns.length; i++) {
            var col = this.columns[i];

            var rs = rsMap[col.name] || null;
            var changed = this.changes[col.name] ? (this.changes[col.name] === '__DROP__' ? 'fte-changed fte-drop-row' : 'fte-changed') : '';
            var systemClass = !col.isCustom ? ' fte-system-row' : '';
            rowNum++;

            html += '<tr class="' + changed + systemClass + '" data-col="' + this.escapeHtml(col.name) + '">';
            html += '<td class="fte-col-no">' + rowNum + '</td>';
            html += '<td class="fte-col-name">' + this.escapeHtml(col.name) + (!col.isCustom ? ' <span class="fte-system-tag">system</span>' : '') + '</td>';
            html += '<td class="fte-col-current">' + this.escapeHtml(col.displayType) + '</td>';

            if (!col.isCustom) {
                // System columns: show type as plain text, no dropdown
                html += '<td class="fte-col-readonly"><span class="fte-col-na">—</span></td>';
            } else {
                // New Type dropdown
                var selectClass = this.changes[col.name] ? 'fte-type-select fte-modified' : 'fte-type-select';
                if (this.changes[col.name] === '__DROP__') selectClass += ' fte-drop-selected';
                html += '<td><select class="' + selectClass + '" data-col="' + this.escapeHtml(col.name) + '" data-original="' + this.escapeHtml(col.displayType) + '">';
                var currentInList = allowedTypes.indexOf(col.displayType) !== -1;
                if (!currentInList) {
                    html += '<option value="' + this.escapeHtml(col.displayType) + '" selected>' + this.escapeHtml(col.displayType) + ' (current)</option>';
                }
                for (var j = 0; j < allowedTypes.length; j++) {
                    var selVal = this.changes[col.name] ? this.changes[col.name] : col.displayType;
                    var sel = (allowedTypes[j] === selVal) ? ' selected' : '';
                    html += '<option value="' + allowedTypes[j] + '"' + sel + '>' + allowedTypes[j] + '</option>';
                }
                var dropSel = (this.changes[col.name] === '__DROP__') ? ' selected' : '';
                html += '<option value="__DROP__"' + dropSel + ' class="fte-drop-option">-- DROP COLUMN --</option>';
                html += '</select></td>';
            }

            // Status cell
            if (!col.isCustom) {
                html += '<td><span class="fte-col-na">—</span></td>';
            } else if (!hasUsedData) {
                html += '<td><span class="fte-col-na" title="Could not load form definitions">?</span></td>';
            } else if (usedColMap[col.name.toLowerCase()] && usedColMap[col.name.toLowerCase()].length > 0) {
                var refs = usedColMap[col.name.toLowerCase()];
                html += '<td><span class="fte-used-in-tag" data-refs=\'' + JSON.stringify(refs) + '\'>' +
                    this.escapeHtml(refs[0].formName) + (refs.length > 1 ? ' <span class="fte-used-more">+' + (refs.length - 1) + ' more</span>' : '') +
                    '</span></td>';
            } else {
                orphanedCount++;
                html += '<td><span class="fte-orphaned-tag" title="Not referenced in any form of current app version &amp; all published apps">orphaned</span></td>';
            }

            // Byte size column
            if (hasByteInfo) {
                html += '<td class="fte-td-right fte-col-bytes">';
                if (rs) {
                    html += rs.estimatedBytes.toLocaleString();
                    if (rs.isOffPage) {
                        html += ' <span class="fte-rs-offpage-tag">off-page</span>';
                    }
                } else {
                    html += '<span class="fte-col-na">—</span>';
                }
                html += '</td>';

                // Indexed column
                html += '<td class="fte-td-center">';
                if (rs && rs.indexed) {
                    html += '<i class="las la-key fte-indexed-icon" title="Indexed"></i>';
                }
                html += '</td>';
            }

            html += '</tr>';
        }

        html += '</tbody></table>';

        // Index section
        if (hasRowSizeBar && this.rowSizeData.indexes && this.rowSizeData.indexes.length > 0) {
            var rsColumns = this.rowSizeData.columns;
            html += '<div class="fte-rs-index-section">';
            html += '<div class="fte-rs-section-title"><i class="las la-key"></i> Indexes</div>';

            var indexes = this.rowSizeData.indexes;
            for (var i = 0; i < indexes.length; i++) {
                var idx = indexes[i];
                var idxType = idx.nonUnique === 0 ? (idx.keyName === 'PRIMARY' ? 'PRIMARY' : 'UNIQUE') : 'INDEX';
                var idxBytes = 0;
                var colParts = [];

                for (var j = 0; j < idx.columns.length; j++) {
                    var idxCol = idx.columns[j];
                    var colBytes = 0;
                    if (idxCol.subPart) {
                        colBytes = idxCol.subPart * 4;
                        colParts.push(idxCol.columnName + '(' + idxCol.subPart + ')');
                    } else {
                        for (var k = 0; k < rsColumns.length; k++) {
                            if (rsColumns[k].name === idxCol.columnName) {
                                colBytes = rsColumns[k].estimatedBytes;
                                break;
                            }
                        }
                        colParts.push(idxCol.columnName);
                    }
                    idxBytes += colBytes;
                }

                var idxLimit = this.rowSizeData.indexKeyLimit || 3072;
                var idxPct = Math.min(100, Math.round(idxBytes / idxLimit * 100));
                var idxBarClass = idxPct >= 90 ? 'fte-bar-danger' : idxPct >= 70 ? 'fte-bar-warning' : 'fte-bar-ok';
                var idxNumClass = idxPct >= 90 ? 'fte-rs-danger' : idxPct >= 70 ? 'fte-rs-warning' : '';

                html += '<div class="fte-rs-index-item">' +
                    '<div class="fte-rs-index-header">' +
                        '<span class="fte-rs-index-name">' + this.escapeHtml(idx.keyName) + '</span>' +
                        '<span class="fte-rs-index-type">' + idxType + '</span>' +
                        '<span class="fte-rs-index-cols">' + this.escapeHtml(colParts.join(', ')) + '</span>' +
                        '<span class="fte-rs-index-bytes ' + idxNumClass + '">' +
                            idxBytes.toLocaleString() + ' / ' + idxLimit.toLocaleString() + ' bytes (' + idxPct + '%)' +
                        '</span>' +
                    '</div>' +
                    '<div class="fte-rs-bar-track fte-rs-bar-track-sm">' +
                        '<div class="fte-rs-bar ' + idxBarClass + '" style="width:' + idxPct + '%"></div>' +
                    '</div>' +
                '</div>';
            }

            html += '</div>';
        }

        if (hasRowSizeBar) {
            var footnotes = {
                mysql:      'InnoDB row size limit: 8,126 bytes/row (16KB page). TEXT/BLOB/JSON stored off-page in DYNAMIC format (20-byte pointer inline). VARCHAR estimate uses utf8mb4 worst-case (4 bytes/char + 2). Index key limit: 3,072 bytes.',
                oracle:     'Oracle row size limit: ~8,000 bytes/row (default 8KB block). Rows exceeding the limit are row-chained across blocks. CLOB/BLOB/XMLTYPE stored as LOB segments (36-byte locator inline). VARCHAR2 estimate assumes BYTE semantics.',
                mssql:      'SQL Server row size limit: 8,060 bytes/row (8KB page). TEXT/NTEXT/IMAGE stored off-row (16-byte pointer inline). NVARCHAR uses 2 bytes/char. MAX types use 8,000 byte estimate for inline portion.',
                postgresql: 'PostgreSQL row size limit: 8,160 bytes/row (8KB page). Values exceeding ~2KB are stored via TOAST (20-byte pointer inline). VARCHAR/CHAR estimate uses declared character length in bytes.',
                unknown:    'Row size limit: ~8,126 bytes/row (estimated). Large values may be stored off-page depending on the database engine.'
            };
            html += '<div class="fte-rs-footnote">' + (footnotes[this.dbType] || footnotes.unknown) + '</div>';
        }

        $('.fte-body').html(html);

        var self = this;

        // Show/hide the orphaned button and add forms summary
        if (hasUsedData && orphanedCount > 0) {
            var summaryHtml = '<div class="fte-used-summary">' +
                '<i class="las la-info-circle"></i> ' +
                '<b>' + orphanedCount + '</b> orphaned column' + (orphanedCount > 1 ? 's' : '') +
                ' not referenced in any form of current app version &amp; all published apps' +
            '</div>';
            $('.fte-body').append(summaryHtml);
            $('.fte-select-orphaned-btn').text('Select ' + orphanedCount + ' Orphaned for Drop').show();

            // Async check which orphaned columns have actual data
            var orphanedCols = [];
            $('.fte-orphaned-tag').each(function() {
                orphanedCols.push($(this).closest('tr').data('col'));
            });
            if (orphanedCols.length > 0) {
                self.checkOrphanedData(orphanedCols);
            }
        } else {
            $('.fte-select-orphaned-btn').hide();
        }

        $('.fte-type-select:not(:disabled)').change(function() {
            var colName = $(this).data('col');
            var original = $(this).data('original');
            var newType = $(this).val();

            if (newType !== original) {
                self.changes[colName] = newType;
                var isDrop = (newType === '__DROP__');
                $(this).toggleClass('fte-modified', !isDrop).toggleClass('fte-drop-selected', isDrop);
                $(this).closest('tr').addClass('fte-changed').toggleClass('fte-drop-row', isDrop);
            } else {
                delete self.changes[colName];
                $(this).removeClass('fte-modified fte-drop-selected');
                $(this).closest('tr').removeClass('fte-changed fte-drop-row');
            }

            self.updateStatus();
        });
    },

    checkOrphanedData: function(orphanedCols) {
        var self = this;
        $.ajax({
            url: self.serviceUrl + '?action=checkOrphanedData',
            method: 'POST',
            contentType: 'application/json',
            data: JSON.stringify({ tableName: self.tableName, columns: orphanedCols }),
            dataType: 'json',
            success: function(data) {
                if (!data || !data.hasData) return;
                for (var col in data.hasData) {
                    var $tag = $('tr[data-col="' + col + '"] .fte-orphaned-tag');
                    if ($tag.length === 0) continue;
                    if (data.hasData[col]) {
                        $tag.addClass('fte-orphaned-has-data')
                            .attr('title', 'Orphaned — column has existing data, dropping will cause data loss');
                        $tag.append(' <span class="fte-orphaned-data-flag">has data</span>');
                    } else {
                        $tag.addClass('fte-orphaned-empty')
                            .attr('title', 'Orphaned — column is empty, safe to drop');
                        $tag.append(' <span class="fte-orphaned-data-flag">empty</span>');
                    }
                }
            }
        });
    },

    selectOrphanedForDrop: function() {
        if (!this.usedColumnsData || !this.usedColumnsData.usedColumns) return;
        var usedColMap = this.usedColumnsData.usedColumns;
        var self = this;
        $('.fte-type-select').each(function() {
            var colName = $(this).data('col');
            if ((!usedColMap[colName.toLowerCase()] || usedColMap[colName.toLowerCase()].length === 0) && self.changes[colName] !== '__DROP__') {
                self.changes[colName] = '__DROP__';
                $(this).val('__DROP__').removeClass('fte-modified').addClass('fte-drop-selected');
                $(this).closest('tr').addClass('fte-changed fte-drop-row');
            }
        });
        this.updateStatus();
    },

    updateStatus: function() {
        var keys = Object.keys(this.changes);
        var dropCount = 0;
        var alterCount = 0;
        for (var i = 0; i < keys.length; i++) {
            if (this.changes[keys[i]] === '__DROP__') dropCount++;
            else alterCount++;
        }
        var total = dropCount + alterCount;
        if (total === 0) {
            $('.fte-status').text('No changes');
            $('.fte-apply-btn').prop('disabled', true);
        } else {
            var parts = [];
            if (alterCount > 0) parts.push(alterCount + ' to change');
            if (dropCount > 0) parts.push(dropCount + ' to drop');
            $('.fte-status').text(parts.join(', '));
            $('.fte-apply-btn').prop('disabled', false);
        }
    },

    showConfirmation: function() {
        var changeKeys = Object.keys(this.changes);
        if (changeKeys.length === 0) return;

        var changesHtml = '';
        var hasDrops = false;
        for (var i = 0; i < changeKeys.length; i++) {
            var col = changeKeys[i];
            var original = '';
            for (var j = 0; j < this.columns.length; j++) {
                if (this.columns[j].name === col) {
                    original = this.columns[j].displayType;
                    break;
                }
            }
            if (this.changes[col] === '__DROP__') {
                hasDrops = true;
                changesHtml += '<div class="fte-confirm-drop"><b>' + this.escapeHtml(col) + '</b>: DROP COLUMN (data will be permanently deleted)</div>';
            } else {
                changesHtml += '<div>' + this.escapeHtml(col) + ': ' + this.escapeHtml(original) + ' &rarr; ' + this.escapeHtml(this.changes[col]) + '</div>';
            }
        }

        var self = this;
        var requiredName = this.formName;
        var warningText = hasDrops
            ? 'This will permanently delete column data and alter column types. This action <strong>CANNOT</strong> be undone.'
            : 'Changing column types may cause data loss if existing data is incompatible with the new type. This action <strong>CANNOT</strong> be undone.';

        var ackHtml = '<div class="fte-confirm-banner">Unexpected bad things will happen if you don\'t read this!</div>' +
            '<div class="fte-confirm-body">' +
                '<p>' + warningText + '</p>' +
                '<div class="fte-confirm-changes">' + changesHtml + '</div>' +
                '<div class="fte-confirm-ack">' +
                    '<label>Please type the form name <strong>' + this.escapeHtml(requiredName) + '</strong> to proceed:</label>' +
                    '<input type="text" class="fte-confirm-input" placeholder="' + this.escapeHtml(requiredName) + '" autocomplete="off" />' +
                '</div>' +
            '</div>';

        if (typeof UI !== 'undefined' && typeof UI.confirm === 'function') {
            UI.confirm(ackHtml, function() {
                if ($('.fte-confirm-input').val() !== requiredName) return;
                self.applyChanges();
            }, {
                isHtml: true,
                confirmButtonLabel: 'Confirm & Apply',
                confirmButtonClass: 'dialog-btn-danger'
            });

            setTimeout(function() {
                $('.dialog-btn-danger').prop('disabled', true);
                $('.fte-confirm-input').on('input', function() {
                    $('.dialog-btn-danger').prop('disabled', $(this).val() !== requiredName);
                });
            }, 100);
        } else {
            var html = '<div class="fte-confirm-overlay">' +
                '<div class="fte-confirm-box">' +
                    '<div class="fte-confirm-header">' +
                        '<h4>Confirm Column Type Changes</h4>' +
                        '<button class="fte-confirm-close">&times;</button>' +
                    '</div>' +
                    ackHtml +
                    '<div class="fte-confirm-buttons">' +
                        '<button class="fte-confirm-no">Cancel</button>' +
                        '<button class="fte-confirm-yes" disabled>Confirm &amp; Apply</button>' +
                    '</div>' +
                '</div>' +
            '</div>';

            $('body').append(html);

            function closeOverlay() { $('.fte-confirm-overlay').remove(); }

            $('.fte-confirm-close').click(closeOverlay);
            $('.fte-confirm-no').click(closeOverlay);
            $('.fte-confirm-overlay').click(function(e) {
                if ($(e.target).hasClass('fte-confirm-overlay')) closeOverlay();
            });

            $('.fte-confirm-input').on('input', function() {
                $('.fte-confirm-yes').prop('disabled', $(this).val() !== requiredName);
            });

            $('.fte-confirm-yes').click(function() {
                if ($(this).prop('disabled')) return;
                closeOverlay();
                self.applyChanges();
            });
        }
    },

    applyChanges: function() {
        var changeKeys = Object.keys(this.changes);
        if (changeKeys.length === 0) return;

        var self = this;
        var pending = changeKeys.slice();
        var errors = [];
        var completed = 0;

        $('.fte-apply-btn').prop('disabled', true).text('Applying...');
        $('.fte-status').text('Applying changes...');

        function next() {
            if (pending.length === 0) {
                if (errors.length > 0) {
                    alert('Some changes failed:\n' + errors.join('\n'));
                }
                self.changes = {};
                self.rowSizeData = null;
                $('.fte-header-bar').hide();
                $('.fte-body').html('<div class="fte-loading"><i class="las la-spinner la-spin"></i><br>Loading...</div>');
                self.loadAll();
                self.updateStatus();
                $('.fte-apply-btn').text('Apply Changes');
                return;
            }

            var colName = pending.shift();
            var newType = self.changes[colName];
            var isDrop = (newType === '__DROP__');

            $.ajax({
                url: self.serviceUrl + '?action=' + (isDrop ? 'dropColumn' : 'alter'),
                method: 'POST',
                contentType: 'application/json',
                data: JSON.stringify(isDrop
                    ? { tableName: self.tableName, columnName: colName }
                    : { tableName: self.tableName, columnName: colName, newType: newType }
                ),
                dataType: 'json',
                success: function(data) {
                    completed++;
                    if (!data.success) {
                        errors.push(colName + ': ' + data.message);
                    }
                    $('.fte-status').text('Applied ' + completed + '/' + changeKeys.length + '...');
                    next();
                },
                error: function(xhr) {
                    completed++;
                    errors.push(colName + ': ' + (xhr.responseText || 'Unknown error'));
                    next();
                }
            });
        }

        next();
    },

    positionDropdown: function($anchor, html) {
        var $dd = $('#fte-hover-dd');
        $dd.find('.fte-hover-dd-inner').html(html);
        $dd.show();
        var offset = $anchor.offset();
        var ddW = $dd.outerWidth();
        var winW = $(window).width();
        var left = offset.left;
        if (left + ddW > winW - 8) left = winW - ddW - 8;
        $dd.css({ top: offset.top + $anchor.outerHeight() + 4, left: left });
    },

    hideDropdown: function() {
        $('#fte-hover-dd').hide();
    },

    escapeHtml: function(str) {
        if (!str) return '';
        return String(str)
            .replace(/&/g, '&amp;')
            .replace(/</g, '&lt;')
            .replace(/>/g, '&gt;')
            .replace(/"/g, '&quot;');
    }
};
