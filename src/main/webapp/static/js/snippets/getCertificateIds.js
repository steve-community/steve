$(document).ready(function() {
    // context path (e.g. "/" or "/steve/") rendered by the layout template
    var ctxPath = $('meta[name="ctx-path"]').attr("content");

    $("#chargeBoxIdList").change(function() {
        var cp = $(this).val();
        $.getJSON(ctxPath + "manager/ajax/" + encodeURIComponent(cp) + "/certificateIds", function(data) {
            var select = $("#installedCertificateId");
            select.empty();
            // build options via DOM, so that values are never interpreted as markup
            $.each(data, function(index, value) {
                select.append($("<option>").val(value).text(value));
            });
            select.prop("disabled", false);
        });
    });
});
