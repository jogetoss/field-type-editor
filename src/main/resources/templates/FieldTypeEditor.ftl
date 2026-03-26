<script>
    $(document).ready(function(){
        setTimeout(function(){

            CustomBuilder.fieldTypeEditorViewInit = function(view){
                var header = $(view).prev();
                $(header).html("");

                $(view).html("");
                $(view).css("overflow", "auto");
                $(view).css("padding", "0px 0px 36px");

                loadCSS(CustomBuilder.contextPath + "/plugin/org.joget.marketplace.form.FieldTypeEditor/css/FieldTypeEditor.css");

                $(view).append('<div id="fieldTypeEditorPanel"><div class="fte-loading"><i class="las la-spinner la-3x la-spin" style="opacity:0.3;"></i><br>Loading columns...</div></div>');

                FieldTypeEditor.serviceUrl = CustomBuilder.contextPath + '/web/json/app/' + CustomBuilder.appId + '/' + CustomBuilder.appVersion + '/plugin/org.joget.marketplace.form.FieldTypeEditor/service';
                FieldTypeEditor.open();
            }

            loadScript(CustomBuilder.contextPath + "/plugin/org.joget.marketplace.form.FieldTypeEditor/js/FieldTypeEditor.js", function() {
                FieldTypeEditor.serviceUrl = CustomBuilder.contextPath + '/web/json/app/' + CustomBuilder.appId + '/' + CustomBuilder.appVersion + '/plugin/org.joget.marketplace.form.FieldTypeEditor/service';
            });

            var $btn = $('#fieldTypeEditor-btn');
            if ($btn.length === 0) {
                $btn = $('<button class="btn btn-light" title="Field Type Editor" id="fieldTypeEditor-btn" type="button" data-bs-toggle="button" aria-pressed="false" data-cbuilder-view="fieldTypeEditor" data-cbuilder-action="switchView" data-view-control=""><i class="las la-database"></i></button>');
                $('.advanced-tools #table-usage-btn').after($btn);
            } else {
                $btn.detach().insertAfter('.advanced-tools #table-usage-btn');
            }

            $btn.off('click').click(function(){
                CustomBuilder.switchView.call($btn[0]);
            });

            if (!window._fieldTypeEditorNavListener) {
                window.navigation.addEventListener("navigate", function(event){
                    $('#fieldTypeEditor-btn').hide();
                    setTimeout(function(){
                        if (typeof CustomBuilder === 'undefined' || CustomBuilder.builderType !== 'form') {
                            $('#fieldTypeEditor-btn').remove();
                        } else {
                            $('#fieldTypeEditor-btn').show();
                        }
                    }, 500);
                });
                window._fieldTypeEditorNavListener = true;
            }

        }, 500);
    });
</script>
